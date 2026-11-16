"""Source-bound surface editing and inverse-sampled voxel deformation.

Compiles to native paste_component operations. Never writes a model or approval.
"""
from collections import deque
import hashlib
import itertools
import json
import math
from pathlib import Path
import subprocess
import sys


KINDS = ("face_extrude", "face_inset", "face_offset", "region_scale",
         "region_bend", "region_twist", "region_taper")
NORMALS = {"east": (0, 1), "west": (0, -1), "up": (1, 1),
           "down": (1, -1), "south": (2, 1), "north": (2, -1)}
MAX_VOLUME = 2_000_000
MAX_WORK = 16_000_000


def runtime():
    entry = Path(__file__).resolve().parents[2] / ".agents/skills/nbtcreator-workspace/nbt.py"
    if not entry.is_file():
        raise ValueError("Missing workspace engine entry; sync nbtcreator-workspace before model edits")
    paths = json.loads(subprocess.check_output(
        [sys.executable, "-B", str(entry), "paths"], text=True, encoding="utf8"))
    if paths["scripts"] not in sys.path:
        sys.path.insert(0, paths["scripts"])
    return paths


def digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def canonical(value):
    return hashlib.sha256(json.dumps(value, sort_keys=True, separators=(",", ":"),
                                     allow_nan=False).encode()).hexdigest()


def keys(value, allowed, required=()):
    if not isinstance(value, dict) or set(value) - set(allowed):
        raise ValueError("Unknown fields or expected an object")
    if set(required) - set(value):
        raise ValueError("Missing fields: " + ", ".join(sorted(set(required) - set(value))))


def number(value, label, low=-math.inf, high=math.inf, integer=False):
    if type(value) not in ((int,) if integer else (int, float)) or not math.isfinite(value):
        raise ValueError(label + " must be a finite " + ("integer" if integer else "number"))
    if not low <= value <= high:
        raise ValueError(label + " out of range")
    return value


def vector(value, integer=False):
    if not isinstance(value, (list, tuple)) or len(value) != 3:
        raise ValueError("Expected XYZ vector")
    return tuple(number(v, "XYZ", integer=integer) for v in value)


def bounds(value, size):
    keys(value, {"lo", "hi"}, {"lo", "hi"})
    lo, hi = vector(value["lo"], True), vector(value["hi"], True)
    if any(not 0 <= lo[i] <= hi[i] < size[i] for i in range(3)):
        raise ValueError("Bounds exceed model")
    if math.prod(hi[i] - lo[i] + 1 for i in range(3)) > MAX_VOLUME:
        raise ValueError("Selection exceeds 2000000 voxel limit")
    return lo, hi


def inside(p, lo, hi):
    return all(lo[i] <= p[i] <= hi[i] for i in range(3))


def points(lo, hi):
    return itertools.product(*(range(lo[i], hi[i] + 1) for i in range(3)))


def solid(value):
    return value.split("[")[0] not in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air")


def full_cube(value, deform=False):
    from nbt_collision import FULL_CUBES
    from nbt_registry import effective
    name, props = effective(value)
    directional = {"axis", "facing", "rotation", "north", "south", "east", "west", "shape", "hinge"}
    if name.removeprefix("minecraft:") not in FULL_CUBES or (deform and directional & props.keys()):
        raise ValueError("Unsupported block for " + ("deformation: " if deform else "surface edit: ") + value)


def face_selection(model, face):
    keys(face, {"lo", "hi", "seed", "normal", "match", "face_sha256"},
         {"lo", "hi", "seed", "normal"})
    lo, hi = bounds({k: face[k] for k in ("lo", "hi")}, model.size)
    seed = vector(face["seed"], True)
    if face["normal"] not in NORMALS or face.get("match", "state") not in ("state", "solid"):
        raise ValueError("Invalid normal/match")
    axis, sign = NORMALS[face["normal"]]
    if not inside(seed, lo, hi):
        raise ValueError("Face seed is outside selection")

    def eligible(p):
        if not inside(p, lo, hi) or p[axis] != seed[axis] or not solid(model.get(p)):
            return False
        q = list(p); q[axis] += sign
        return (not model.in_bounds(q) or not solid(model.get(tuple(q)))) and (
            face.get("match", "state") == "solid" or model.get(p) == model.get(seed))

    if not eligible(seed):
        raise ValueError("Seed must be a solid voxel with an exposed face")
    selected = {seed}; pending = deque([seed])
    axes = [i for i in range(3) if i != axis]
    while pending:
        p = pending.popleft()
        for a in axes:
            for delta in (-1, 1):
                q = list(p); q[a] += delta; q = tuple(q)
                if q not in selected and eligible(q):
                    selected.add(q); pending.append(q)
    for value in {model.get(p) for p in selected}:
        full_cube(value)
    fingerprint = canonical(dict(geometry=model.fingerprint(), normal=face["normal"],
                                 voxels=sorted(selected)))
    if face.get("face_sha256", fingerprint) != fingerprint:
        raise ValueError("Face selection changed; query surface-context again")
    return selected, axis, sign, fingerprint


def surface_context(model, walls, face):
    selected, axis, sign, fingerprint = face_selection(model, face)
    return dict(face_sha256=fingerprint, normal=face["normal"], count=len(selected),
                plane=next(iter(selected))[axis] + (1 if sign > 0 else 0),
                voxels=[dict(position=list(p), state=model.get(p), wall=p in walls)
                        for p in sorted(selected)], asset_written=False)


def _surface(model, walls, op):
    selected, axis, sign, fingerprint = face_selection(model, op["face"])
    axes = [i for i in range(3) if i != axis]
    mask = {tuple(p[a] for a in axes): p for p in selected}
    edits = {}; owners = {}

    def write(p, value, wall):
        if not model.in_bounds(p):
            raise ValueError("Surface operation exceeds model")
        edits[p] = value; owners[p] = wall and solid(value)

    if op["kind"] == "face_offset":
        amount = number(op["amount"], "amount", -32, 32, True)
        if not amount:
            raise ValueError("Offset must be nonzero")
        if len(mask) * (2*abs(amount)+1)**2 > MAX_WORK:
            raise ValueError("Contour offset exceeds work limit")
        result = set(mask)
        for _ in range(abs(amount)):
            if amount > 0:
                result |= {(u + du, v + dv) for u, v in result
                           for du, dv in ((1, 0), (-1, 0), (0, 1), (0, -1))}
            else:
                result = {(u, v) for u, v in result if all((u + du, v + dv) in result
                          for du, dv in ((1, 0), (-1, 0), (0, 1), (0, -1)))}
            if not result or len(result) > MAX_VOLUME:
                raise ValueError("Offset collapses the contour or exceeds selection limit")
        for uv in set(mask) - result:
            write(mask[uv], "minecraft:air", False)
        ordered = sorted(mask)
        if len(result - set(mask)) * len(mask) > MAX_WORK:
            raise ValueError("Contour material propagation exceeds work limit")
        for uv in sorted(result - set(mask)):
            nearest = min(ordered, key=lambda q: (abs(q[0]-uv[0])+abs(q[1]-uv[1]), q))
            src = mask[nearest]; p = list(src)
            for a, v in zip(axes, uv): p[a] = v
            write(tuple(p), model.get(src), src in walls)
    else:
        if op["kind"] == "face_inset":
            width = number(op["amount"], "amount", 1, 32, True)
            if len(mask) * width > MAX_WORK: raise ValueError("Inset exceeds work limit")
            core = set(mask)
            for _ in range(width):
                core = {(u, v) for u, v in core if all((u+du, v+dv) in core
                        for du, dv in ((1, 0), (-1, 0), (0, 1), (0, -1)))}
            if not core:
                raise ValueError("Inset collapses the face")
            selected = {mask[uv] for uv in core}
            distance = -number(op["depth"], "depth", 1, 32, True)
        else:
            distance = number(op["distance"], "distance", -32, 32, True)
            if not distance:
                raise ValueError("Extrusion distance must be nonzero")
        if len(selected) * abs(distance) > MAX_VOLUME:
            raise ValueError("Surface operation exceeds work limit")
        for src in sorted(selected):
            for step in range(abs(distance)):
                p = list(src); p[axis] += sign * (step + 1 if distance > 0 else -step)
                p = tuple(p)
                if distance < 0 and (not model.in_bounds(p) or not solid(model.get(p))):
                    raise ValueError("Inward extrusion crosses an empty cell or model boundary")
                if distance < 0: full_cube(model.get(p))
                write(p, model.get(src) if distance > 0 else "minecraft:air", src in walls)
    # Only selected source cells (and inward columns) are author-intended replacements.
    owned = set(selected)
    if op["kind"] != "face_offset" and distance < 0:
        owned |= set(edits)
    return edits, owners, owned, dict(face_sha256=fingerprint, selected_faces=len(selected))


def _rot(u, v, angle):
    c, s = math.cos(angle), math.sin(angle)
    return c*u - s*v, s*u + c*v


def _trig_range(a, b, cosine=False):
    fn = math.cos if cosine else math.sin
    # sin extrema are pi/2+k*pi; cos extrema are k*pi.
    samples = [a, b] + [(0 if cosine else math.pi/2) + k*math.pi for k in range(-8, 9)
                        if a <= (0 if cosine else math.pi/2) + k*math.pi <= b]
    return min(map(fn, samples)), max(map(fn, samples))


def _deform(model, walls, op, write_lo, write_hi):
    lo, hi = bounds({k: op[k] for k in ("lo", "hi")}, model.size)
    source = {p: model.get(p) for p in points(lo, hi) if solid(model.get(p))}
    if not source:
        raise ValueError("Empty deformation source")
    for value in set(source.values()): full_cube(value, deform=True)
    pivot = vector(op["pivot"])
    if any(not 0 <= pivot[i] <= model.size[i] for i in range(3)):
        raise ValueError("Pivot must be inside the continuous model bounds")
    kind = op["kind"]
    corners = list(itertools.product(*((lo[i], hi[i]+1) for i in range(3))))
    envelope = []
    if kind == "region_scale":
        factors = vector(op["factors"])
        if any(not 0.125 <= f <= 8 for f in factors):
            raise ValueError("Scale factors must be 0.125..8")
        envelope = [tuple(pivot[i]+(p[i]-pivot[i])*factors[i] for i in range(3)) for p in corners]

        def inverse(p): return tuple(pivot[i]+(p[i]-pivot[i])/factors[i] for i in range(3))
    else:
        if op["axis"] not in ("x", "y", "z"):
            raise ValueError("Invalid deformation axis")
        axis = "xyz".index(op["axis"])
        a, b = [i for i in range(3) if i != axis]
        start, length = lo[axis], hi[axis]+1-lo[axis]
        if kind == "region_taper":
            scales = op["scales"]
            if not isinstance(scales, list) or len(scales) != 2:
                raise ValueError("Taper needs two scales")
            f0, f1 = [number(f, "taper scale", 0.125, 8) for f in scales]

            def factor(s): return f0+(f1-f0)*(s-start)/length

            for p in corners:
                q = list(p)
                for i in (a, b): q[i] = pivot[i]+(p[i]-pivot[i])*factor(p[axis])
                envelope.append(q)

            def inverse(p):
                q = list(p); f = factor(p[axis])
                if f <= 0: return None
                for i in (a, b): q[i] = pivot[i]+(p[i]-pivot[i])/f
                return q
        elif kind == "region_twist":
            angle = math.radians(number(op["angle_degrees"], "twist angle", -360, 360))
            if not angle: raise ValueError("Twist angle must be nonzero")
            # Extremes of a rotating rectangle occur at a corner, endpoint or quadrant.
            for p in corners:
                u, v = p[a]-pivot[a], p[b]-pivot[b]
                phase = math.atan2(v, u); radius = math.hypot(u, v)
                for t in (0, 1):
                    q = list(p); q[a], q[b] = _rot(u, v, angle*t)
                    q[a] += pivot[a]; q[b] += pivot[b]; envelope.append(q)
                for i, cosine in ((a, True), (b, False)):
                    for val in _trig_range(min(phase, phase+angle), max(phase, phase+angle), cosine):
                        q = list(p); q[i] = pivot[i]+radius*val; envelope.append(q)

            def inverse(p):
                q = list(p)
                q[a], q[b] = _rot(p[a]-pivot[a], p[b]-pivot[b], -angle*(p[axis]-start)/length)
                q[a] += pivot[a]; q[b] += pivot[b]
                return q
        else:
            if op["bend_axis"] not in ("x", "y", "z") or op["bend_axis"] == op["axis"]:
                raise ValueError("bend_axis must be perpendicular to axis")
            a = "xyz".index(op["bend_axis"])
            degrees = number(op["angle_degrees"], "bend angle", -150, 150)
            if abs(degrees) < .1: raise ValueError("Bend angle magnitude must be at least 0.1 degree")
            sign = 1 if degrees > 0 else -1
            angle = math.radians(abs(degrees)); radius = length/angle
            radii = sorted(radius+sign*(p[a]-pivot[a]) for p in corners)
            if radii[0] <= 0:
                raise ValueError("Bend crosses curvature centre; reduce angle or change pivot")
            c_range, s_range = _trig_range(0, angle, True), _trig_range(0, angle)
            for r, c, s, p in itertools.product((radii[0], radii[-1]), c_range, s_range, corners):
                q = list(p); q[a] = pivot[a]+sign*(r*c-radius); q[axis] = start+r*s
                envelope.append(q)

            def inverse(p):
                u, s = radius+sign*(p[a]-pivot[a]), p[axis]-start
                theta = math.atan2(s, u)
                if not -1e-9 <= theta <= angle+1e-9: return None
                q = list(p); q[axis] = start+radius*theta
                q[a] = pivot[a]+sign*(math.hypot(u, s)-radius)
                return q
    # Reject clipping, including the continuous transformed source domain.
    target_lo = tuple(math.floor(min(p[i] for p in envelope)+1e-9) for i in range(3))
    target_hi = tuple(math.ceil(max(p[i] for p in envelope)-1e-9)-1 for i in range(3))
    if not inside(target_lo, write_lo, write_hi) or not inside(target_hi, write_lo, write_hi):
        raise ValueError("Deformed domain exceeds write_bounds; required envelope " + str((target_lo, target_hi)))
    edits = {p: "minecraft:air" for p in source}; owners = {p: False for p in source}
    sampled = set()
    for p in points(target_lo, target_hi):
        q = inverse(tuple(v+0.5 for v in p))
        if q is None: continue
        src = tuple(math.floor(v) for v in q)
        if src in source:
            edits[p] = source[src]; owners[p] = src in walls; sampled.add(src)
    if not sampled:
        raise ValueError("Deformation erased the entire selection at voxel resolution")
    return edits, owners, set(source), dict(resampling="inverse_nearest_cell", sampled_source_voxels=len(sampled),
                                          source_voxels=len(source), unsampled_source_voxels=len(source)-len(sampled),
                                          target_lo=target_lo, target_hi=target_hi)


def operation_schema(kind):
    xyz = {"type": "array", "items": {"type": "integer"}, "minItems": 3, "maxItems": 3}
    real_xyz = {**xyz, "items": {"type": "number"}}
    box = {"type": "object", "properties": {"lo": xyz, "hi": xyz},
           "required": ["lo", "hi"], "additionalProperties": False}
    face = {"type": "object", "properties": {"lo": xyz, "hi": xyz, "seed": xyz,
            "normal": {"enum": list(NORMALS)}, "match": {"enum": ["state", "solid"]},
            "face_sha256": {"type": "string"}}, "required": ["lo", "hi", "seed", "normal"],
            "additionalProperties": False}
    props = {"kind": {"const": kind}, "label": {"type": "string", "minLength": 1},
             "write_bounds": box, "overwrite": {"type": "boolean", "default": False},
             "max_writes": {"type": "integer", "minimum": 0, "default": 4096}}
    required = ["kind", "label", "write_bounds"]
    if kind.startswith("face_"):
        props["face"] = face; required.append("face")
        parameters = {"face_extrude": ["distance"], "face_inset": ["amount", "depth"],
                      "face_offset": ["amount"]}[kind]
        for name in parameters:
            positive = kind == "face_inset"
            props[name] = {"type": "integer", "minimum": 1 if positive else -32, "maximum": 32}
            if not positive: props[name]["not"] = {"const": 0}
        required += parameters
    else:
        props.update(lo=xyz, hi=xyz, pivot=real_xyz); required += ["lo", "hi", "pivot"]
        if kind == "region_scale":
            props["factors"] = {**real_xyz, "items": {"type": "number", "minimum": .125, "maximum": 8}}
            required.append("factors")
        else:
            props["axis"] = {"enum": ["x", "y", "z"]}; required.append("axis")
            if kind == "region_taper":
                props["scales"] = {"type": "array", "items": {"type": "number", "minimum": .125, "maximum": 8},
                                   "minItems": 2, "maxItems": 2}; required.append("scales")
            else:
                limit = 150 if kind == "region_bend" else 360
                props["angle_degrees"] = {"type": "number", "minimum": -limit, "maximum": limit,
                                           "not": {"const": 0}}; required.append("angle_degrees")
                if kind == "region_bend":
                    props["angle_degrees"]["anyOf"] = [{"maximum": -.1}, {"minimum": .1}]
                    props["bend_axis"] = {"enum": ["x", "y", "z"]}; required.append("bend_axis")
    return dict(type="object", properties=props, required=required, additionalProperties=False)


def capabilities():
    request = dict(type="object", properties={
        "source": {"type": "string"}, "source_sha256": {"type": "string", "pattern": "^[a-f0-9]{64}$"},
        "context": {"type": "string"}, "context_sha256": {"type": "string", "pattern": "^[a-f0-9]{64}$"},
        "cameras": {"type": "string"}, "cameras_sha256": {"type": "string", "pattern": "^[a-f0-9]{64}$"},
        "max_changed_blocks": {"type": "integer", "minimum": 0},
        "operations": {"type": "array", "minItems": 1, "maxItems": 32,
                       "items": {"oneOf": [operation_schema(k) for k in KINDS]}}},
        required=["source", "source_sha256", "context", "context_sha256", "max_changed_blocks", "operations"],
        additionalProperties=False, dependentRequired={"cameras": ["cameras_sha256"], "cameras_sha256": ["cameras"]})
    return dict(tools=list(KINDS), request_schema=request,
                operation_parameters={k: operation_schema(k) for k in KINDS},
                limits=dict(volume=MAX_VOLUME, steps=32, per_native_patch=65536, native_operations=128),
                native_output="source-bound control request with paste_component operations",
                commands=["surface-context", "edit-compile", "edit-run"],
                wall_policy="preserve sampled source ownership; air removes ownership",
                face_metric="4-neighbour coplanar selection; Manhattan contour offset",
                deformation_blocks="known full cubes without directional properties",
                asset_written=False, approval_created=False)


def compile_operations(model, walls, operations, protected=(), maximum=4096):
    from nbt_assembly import Volume
    from nbt_change_policy import enforce_changes
    from nbt_detail_control import simulate_plan
    from nbt_operation_parameters import validate_operation
    if not isinstance(operations, list) or not 1 <= len(operations) <= 32:
        raise ValueError("Expected 1..32 edit operations")
    number(maximum, "max_changed_blocks", 0, integer=True)
    virtual = Volume(model.size); virtual.blocks = dict(model.blocks); mask = set(walls)
    reports = []; work = 0
    for op in operations:
        if not isinstance(op, dict) or op.get("kind") not in KINDS: raise ValueError("Unknown edit kind")
        schema = operation_schema(op["kind"])
        keys(op, schema["properties"], schema["required"])
        if not isinstance(op["label"], str) or not op["label"].strip(): raise ValueError("Label required")
        if type(op.get("overwrite", False)) is not bool: raise ValueError("overwrite must be boolean")
        lo, hi = bounds(op["write_bounds"], model.size)
        work += math.prod(hi[i]-lo[i]+1 for i in range(3))
        if work > MAX_WORK: raise ValueError("Edit sequence exceeds sample work budget")
        if op["kind"].startswith("face_"):
            edits, ownership, owned, report = _surface(virtual, mask, op)
        else:
            edits, ownership, owned, report = _deform(virtual, mask, op, lo, hi)
        for p, value in edits.items():
            if not inside(p, lo, hi): raise ValueError("Actual edit exceeds write_bounds: " + str(p))
            if p not in owned and solid(virtual.get(p)) and not op.get("overwrite", False):
                if value != virtual.get(p) or ownership[p] != (p in mask):
                    raise ValueError("Destination occupied outside source selection: " + str(p))
        after = Volume(model.size); after.blocks = dict(virtual.blocks); new_mask = set(mask)
        for p, value in edits.items():
            after.put(p, value)
            if ownership[p]: new_mask.add(p)
            else: new_mask.discard(p)
        difference = enforce_changes(virtual.blocks, after.blocks, mask, new_mask, protected,
                                     number(op.get("max_writes", 4096), "max_writes", 0, integer=True))
        enforce_changes(model.blocks, after.blocks, walls, new_mask, protected, maximum)
        reports.append(dict(kind=op["kind"], label=op["label"], **report, **difference))
        virtual, mask = after, new_mask
    difference = enforce_changes(model.blocks, virtual.blocks, walls, mask, protected, maximum, require_change=True)
    # Emit only the final diff. Explicit body/wall patches also retain mask-only edits.
    changed = {p for p in model.blocks.keys() | virtual.blocks.keys() | set(walls) | mask
               if model.get(p) != virtual.get(p) or (p in walls) != (p in mask)}
    native = []
    groups = {}
    for p in changed:
        groups.setdefault((p in mask, *(v//48 for v in p)), []).append(p)
    for group, coords in sorted(groups.items()):
        wall = group[0]
        coords.sort()
        for start in range(0, len(coords), 65536):
            chunk = coords[start:start+65536]
            lo = [min(p[i] for p in chunk) for i in range(3)]
            hi = [max(p[i] for p in chunk) for i in range(3)]
            palette = sorted({virtual.get(p) for p in chunk}); indexes = {v: i for i, v in enumerate(palette)}
            operation = dict(kind="paste_component", label="形状编辑 · " + ("墙层" if wall else "主体/清除"),
                             lo=lo, hi=hi, palette=palette,
                             voxels=[[p[i]-lo[i] for i in range(3)] + [indexes[virtual.get(p)]] for p in chunk],
                             classification="wall" if wall else "body", overwrite=True, max_writes=len(chunk),
                             write_bounds=dict(lo=lo, hi=hi, allow_overwrite=True))
            validate_operation({k: v for k, v in operation.items() if k != "write_bounds"})
            native.append(operation)
    if len(native) > 128: raise ValueError("Native operation limit exceeded")
    # Exercise exactly the same candidate pipeline as preview and final writer.
    replay, replay_walls, _ = simulate_plan(model, walls, dict(operations=native),
                                           dict(mode="standalone", openings=[], max_changed_blocks=maximum))
    enforce_changes(model.blocks, replay.blocks, walls, replay_walls, protected, maximum)
    if replay.blocks != virtual.blocks or replay_walls != mask:
        raise ValueError("Native replay differs from compiled candidate")
    return dict(operations=native, report=dict(steps=reports, **difference, asset_written=False,
                approval_created=False, runtime_verified=False, design="pending_visual_review"))


def bound_source(request):
    runtime()
    from nbt_refine import read_master
    source = Path(request["source"]).resolve()
    if request["source_sha256"] != digest(source): raise ValueError("Source hash mismatch")
    model, walls = read_master(source)
    if request["source_sha256"] != digest(source): raise ValueError("Source changed while reading")
    return source, model, walls


def compile_bound(request):
    keys(request, {"source", "source_sha256", "context", "context_sha256", "cameras", "cameras_sha256",
                   "operations", "max_changed_blocks"},
         {"source", "source_sha256", "context", "context_sha256", "operations", "max_changed_blocks"})
    source, model, walls = bound_source(request)
    from nbt_detail_control import normalize_context, compile_plan, default_settings
    from nbt_refine import protections
    context = Path(request["context"]).resolve()
    if digest(context) != request["context_sha256"]: raise ValueError("Context hash mismatch")
    cameras = Path(request["cameras"]).resolve() if request.get("cameras") else None
    if bool(cameras) != bool(request.get("cameras_sha256")): raise ValueError("Camera path/hash must be paired")
    if cameras and digest(cameras) != request["cameras_sha256"]: raise ValueError("Camera hash mismatch")
    settings = default_settings(); settings["max_changed_blocks"] = request["max_changed_blocks"]
    settings["style_note"] = "源绑定选面与变形编辑；保留取样材质、显式墙层和原上下文约束"
    config = normalize_context(model, str(context), str(cameras) if cameras else "", settings)
    if "wall_positions" in config: walls = {tuple(p) for p in config["wall_positions"]}
    if any(not model.in_bounds(p) or not solid(model.get(p)) for p in walls):
        raise ValueError("Wall mask must refer to solid source voxels")
    result = compile_operations(model, walls, request["operations"], protections(model, config), request["max_changed_blocks"])
    settings["operations"] = result["operations"]; compile_plan(settings, model.size)
    control = dict(source=str(source), source_sha256=request["source_sha256"], context=str(context), settings=settings)
    if cameras: control["cameras"] = str(cameras)
    binding = dict(source_sha256=request["source_sha256"], context_sha256=request["context_sha256"],
                   cameras_sha256=request.get("cameras_sha256"), control_sha256=canonical(control),
                   geometry_sha256=model.fingerprint())
    if digest(source) != binding["source_sha256"] or digest(context) != binding["context_sha256"]:
        raise ValueError("Source/context changed during compilation")
    if cameras and digest(cameras) != binding["cameras_sha256"]: raise ValueError("Cameras changed during compilation")
    return dict(control_request=control, binding=binding, report=result["report"])


def run_bound(folder, stage, output, snapshot=None):
    """Reject stale/tampered compiled inputs, then call the native read-only pipeline."""
    runtime()
    folder = Path(folder)
    control = json.loads((folder / "control-request.json").read_text(encoding="utf8"))
    record = json.loads((folder / "compilation.json").read_text(encoding="utf8"))
    binding = record["binding"]
    if canonical(control) != binding["control_sha256"]: raise ValueError("Compiled request changed")
    for key in ("source", "context", "cameras"):
        if control.get(key) and digest(control[key]) != binding[key + "_sha256"]:
            raise ValueError(key + " changed; recompile")
    from nbt_detail_control import preview_effect, export_plan
    if stage == "preview": return preview_effect(control, output)
    if stage == "plan": return export_plan(control, output)
    if stage == "validate":
        if not snapshot: raise ValueError("validate requires --snapshot")
        from nbt_candidate import validate_candidate
        return validate_candidate(control, snapshot, output)
    raise ValueError("Unsupported stage; formal export uses the existing explicit workflow")


def main():
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("capabilities")
    query = commands.add_parser("surface-context", help="Read exposed coplanar face cells")
    query.add_argument("--request", type=Path, required=True)
    compile_parser = commands.add_parser("edit-compile", help="Compile edits into a NEW directory, never NBT")
    compile_parser.add_argument("--request", type=Path, required=True)
    compile_parser.add_argument("--output", type=Path, required=True)
    run = commands.add_parser("edit-run", help="Run native read-only candidate stages")
    run.add_argument("--compiled", type=Path, required=True)
    run.add_argument("--stage", choices=("preview", "plan", "validate"), required=True)
    run.add_argument("--snapshot", type=Path)
    run.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        if args.command == "capabilities":
            result = capabilities()
        elif args.command == "edit-run":
            result = run_bound(args.compiled, args.stage, args.output, args.snapshot)
        else:
            if args.request.stat().st_size > 1024*1024: raise ValueError("Request exceeds 1 MiB")
            request = json.loads(args.request.read_text(encoding="utf-8-sig"))
            if args.command == "surface-context":
                keys(request, {"source", "source_sha256", "face"}, {"source", "source_sha256", "face"})
                source, model, walls = bound_source(request)
                result = surface_context(model, walls, request["face"])
                if digest(source) != request["source_sha256"]: raise ValueError("Source changed during query")
                result.update(source=str(source), source_sha256=request["source_sha256"])
            else:
                compiled = compile_bound(request)
                args.output.mkdir(parents=True, exist_ok=False)
                for name, data in (("control-request.json", compiled["control_request"]),
                                   ("compilation.json", {"binding": compiled["binding"], "report": compiled["report"]}),
                                   ("edit-request.json", request)):
                    with (args.output / name).open("x", encoding="utf8", newline="\n") as stream:
                        json.dump(data, stream, ensure_ascii=False, allow_nan=False, indent=2)
                        stream.write("\n")
                result = dict(output=str(args.output), **compiled["report"])
        print(json.dumps(result, ensure_ascii=False, allow_nan=False))
    except (ValueError, TypeError, KeyError, OSError, RecursionError, AssertionError) as error:
        parser.exit(2, "shape-edit: " + str(error) + "\n")


if __name__ == "__main__":
    main()
