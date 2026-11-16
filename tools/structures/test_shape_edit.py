"""Synthetic fixtures only; never grant approval to a workspace model."""
from copy import deepcopy
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from tools.structures import shape_edit as edit

ENGINE_AVAILABLE = (Path(__file__).resolve().parents[2] / ".agents/skills/nbtcreator-workspace/nbt.py").is_file()
if ENGINE_AVAILABLE:
    edit.runtime()
    from nbt_assembly import Volume
    from nbt_detail_control import simulate_plan
    from nbt_refine import save_master, read_master


SCRIPT = Path(__file__).with_name("shape_edit.py")


def face(normal="up", seed=(10, 7, 10), **kwargs):
    return dict(lo=[6, 4, 6], hi=[14, 7, 14], seed=list(seed), normal=normal) | kwargs


def surface(kind="face_extrude", **kwargs):
    return dict(kind=kind, label=kind, face=face(),
                write_bounds=dict(lo=[0, 0, 0], hi=[31, 31, 31])) | kwargs


def deform(kind="region_scale", **kwargs):
    return dict(kind=kind, label=kind, lo=[10, 8, 10], hi=[13, 15, 13], pivot=[12, 8, 12],
                write_bounds=dict(lo=[0, 0, 0], hi=[31, 31, 31])) | kwargs


def plate():
    model = Volume((32, 32, 32)); model.box((8, 4, 8), (12, 7, 12), "stone_bricks")
    return model


def column():
    model = Volume((32, 32, 32)); model.box((10, 8, 10), (13, 15, 13), "stone_bricks")
    return model


def apply(model, ops, walls=(), **kwargs):
    compiled = edit.compile_operations(model, set(walls), ops, **kwargs)
    after, mask, _ = simulate_plan(model, set(walls), dict(operations=compiled["operations"]),
                                   dict(mode="standalone", openings=[], max_changed_blocks=100000))
    return after, mask, compiled


@unittest.skipUnless(ENGINE_AVAILABLE, "optional local nbtcreator-workspace engine not installed")
class FaceTest(unittest.TestCase):
    def test_context_flood_is_coplanar_exposed_and_source_unchanged(self):
        model = plate(); model.put((14, 7, 14), "stone_bricks")
        before = model.fingerprint()
        result = edit.surface_context(model, {(10, 7, 10)}, face())
        self.assertEqual(25, result["count"])
        self.assertEqual(8, result["plane"])
        self.assertEqual(1, sum(v["wall"] for v in result["voxels"]))
        self.assertEqual(before, model.fingerprint())

    def test_extrusion_preserves_per_cell_material_and_wall(self):
        model = plate(); model.put((10, 7, 10), "gold_block")
        selected = face(match="solid")
        selected["face_sha256"] = edit.surface_context(model, set(), selected)["face_sha256"]
        after, walls, _ = apply(model, [surface(face=selected, distance=2)], {(10, 7, 10)})
        self.assertEqual("minecraft:gold_block", after.get((10, 9, 10)))
        self.assertEqual("minecraft:stone_bricks", after.get((9, 9, 10)))
        self.assertEqual({(10, 7, 10), (10, 8, 10), (10, 9, 10)}, walls)

    def test_inward_extrusion_removes_exact_depth(self):
        model = plate()
        after, _, result = apply(model, [surface(distance=-2)])
        self.assertEqual(50, result["report"]["changed_blocks"])
        self.assertEqual("minecraft:air", after.get((10, 6, 10)))
        self.assertEqual("minecraft:stone_bricks", after.get((10, 5, 10)))

    def test_inset_keeps_rim_and_recesses_core(self):
        model = plate()
        after, _, result = apply(model, [surface("face_inset", amount=1, depth=2)])
        self.assertEqual(18, result["report"]["changed_blocks"])
        self.assertEqual("minecraft:air", after.get((10, 6, 10)))
        self.assertEqual(model.get((8, 7, 10)), after.get((8, 7, 10)))

    def test_offset_outward_is_manhattan_and_shrink_removes_rim(self):
        model = plate()
        out, _, result = apply(model, [surface("face_offset", amount=1)])
        self.assertEqual(20, result["report"]["changed_blocks"])
        self.assertEqual("minecraft:stone_bricks", out.get((7, 7, 10)))
        self.assertEqual("minecraft:air", out.get((7, 7, 7)))
        shrunk, _, result = apply(model, [surface("face_offset", amount=-1)])
        self.assertEqual(16, result["report"]["changed_blocks"])
        self.assertEqual("minecraft:air", shrunk.get((8, 7, 10)))
        self.assertEqual("minecraft:stone_bricks", shrunk.get((10, 7, 10)))

    def test_all_six_normals(self):
        for normal, (axis, sign) in edit.NORMALS.items():
            with self.subTest(normal=normal):
                model = Volume((32, 32, 32)); model.box((10, 10, 10), (12, 12, 12), "stone")
                seed = [11, 11, 11]; seed[axis] = 12 if sign > 0 else 10
                selected = dict(lo=[10, 10, 10], hi=[12, 12, 12], seed=seed, normal=normal)
                after, _, _ = apply(model, [surface(face=selected, distance=2)])
                q = seed.copy(); q[axis] += sign*2
                self.assertEqual("minecraft:stone", after.get(tuple(q)))

    def test_holes_are_not_filled_and_selection_is_clipped(self):
        model = plate(); model.put((10, 7, 10), "air")
        selected = face(seed=(9, 7, 9)); selected["hi"][0] = 10
        after, _, _ = apply(model, [surface(face=selected, distance=1)])
        self.assertEqual("minecraft:air", after.get((10, 8, 10)))
        self.assertEqual("minecraft:air", after.get((11, 8, 9)))

    def test_stale_face_and_hidden_seed_are_refused(self):
        model = plate(); selected = face()
        selected["face_sha256"] = "0"*64
        for bad in (selected, face(seed=(10, 6, 10))):
            with self.assertRaises(ValueError): edit.surface_context(model, set(), bad)


@unittest.skipUnless(ENGINE_AVAILABLE, "optional local nbtcreator-workspace engine not installed")
class DeformationTest(unittest.TestCase):
    def test_scale_inverse_sampling_fills_enlarged_cube(self):
        model = column()
        after, walls, _ = apply(model, [deform(factors=[2, 1, 1])], set(model.blocks))
        expected = {(x, y, z) for x in range(8, 16) for y in range(8, 16) for z in range(10, 14)}
        self.assertEqual(expected, set(after.blocks))
        self.assertEqual(expected, walls)

    def test_scale_down_reports_sampling_loss_and_retains_states(self):
        model = column(); model.put((11, 9, 11), "gold_block")
        after, _, result = apply(model, [deform(factors=[.5, .5, .5])])
        self.assertEqual(16, len(after.blocks))
        self.assertIn("minecraft:gold_block", after.blocks.values())
        self.assertGreater(result["report"]["steps"][0]["unsampled_source_voxels"], 0)

    def test_taper_changes_cross_section_along_axis(self):
        model = column()
        after, _, _ = apply(model, [deform("region_taper", axis="y", scales=[1, 2])])
        self.assertEqual(16, sum(p[1] == 8 for p in after.blocks))
        self.assertEqual(64, sum(p[1] == 15 for p in after.blocks))

    def test_twist_rotates_material_and_ownership(self):
        model = column()
        for p in list(model.blocks):
            if p[0] == 13: model.put(p, "gold_block")
        walls = {p for p in model.blocks if p[0] == 13}
        op = deform("region_twist", axis="y", angle_degrees=90)
        after, mask, _ = apply(model, [op], walls)
        self.assertEqual({p for p, v in after.blocks.items() if v == "minecraft:gold_block"}, mask)
        self.assertTrue(any(p[2] == 13 and p[0] < 13 for p in mask))
        self.assertNotEqual(model.fingerprint(), after.fingerprint())

    def test_bend_both_directions_and_each_axis(self):
        model = Volume((32, 32, 32)); model.box((12, 12, 12), (19, 19, 19), "stone")
        for axis in "xyz":
            for angle in (-60, 60):
                with self.subTest(axis=axis, angle=angle):
                    after, _, result = apply(model, [deform("region_bend", lo=[12]*3, hi=[19]*3,
                        pivot=[16]*3, axis=axis, bend_axis="z" if axis != "z" else "x",
                        angle_degrees=angle)], maximum=8192)
                    self.assertTrue(after.blocks)
                    self.assertGreater(result["report"]["changed_blocks"], 0)
                    self.assertEqual({"minecraft:stone"}, set(after.blocks.values()))

    def test_directional_and_partial_blocks_are_refused(self):
        for value in ("oak_log[axis=y]", "stone_brick_stairs[facing=east]", "stone_slab[type=bottom]"):
            model = column(); model.put((11, 10, 11), value)
            with self.assertRaisesRegex(ValueError, "Unsupported block"):
                apply(model, [deform(factors=[2, 1, 1])])

    def test_collision_requires_explicit_overwrite(self):
        model = column(); model.put((8, 8, 10), "gold_block")
        with self.assertRaisesRegex(ValueError, "occupied"):
            apply(model, [deform(factors=[2, 1, 1])])
        after, _, _ = apply(model, [deform(factors=[2, 1, 1], overwrite=True)])
        self.assertEqual("minecraft:stone_bricks", after.get((8, 8, 10)))

    def test_output_clipping_and_bend_foldover_are_refused(self):
        for op in (deform(factors=[8, 1, 8]),
                   deform("region_bend", pivot=[-20, 8, 12], axis="y", bend_axis="x", angle_degrees=-150)):
            with self.assertRaises(ValueError): apply(column(), [op])


@unittest.skipUnless(ENGINE_AVAILABLE, "optional local nbtcreator-workspace engine not installed")
class GuardTest(unittest.TestCase):
    def test_protection_and_budgets_leave_source_unchanged(self):
        model = plate(); before = model.fingerprint()
        cases = [dict(protected={(10, 8, 10)}), dict(maximum=1)]
        for kwargs in cases:
            with self.assertRaises(ValueError): apply(model, [surface(distance=1)], **kwargs)
            self.assertEqual(before, model.fingerprint())
        with self.assertRaises(ValueError): apply(model, [surface(distance=1, max_writes=1)])

    def test_wall_only_protected_change_is_not_lost(self):
        model = column()
        # Equal-state destination with a different ownership must not bypass overwrite/protection.
        model.put((8, 8, 10), "stone_bricks")
        op = deform(factors=[2, 1, 1], overwrite=True)
        with self.assertRaises(ValueError):
            apply(model, [op], set(model.blocks)-{(8, 8, 10)}, protected={(8, 8, 10)})

    def test_unknown_fields_and_invalid_numbers_are_rejected(self):
        cases = [surface(distance=True), surface(distance=0), surface("face_inset", amount=3, depth=1),
                 surface(distance=-5), surface(distance=1, classification="body"),
                 deform(factors=[1, float("nan"), 1]), deform(factors=[1, -1, 1]),
                 deform("region_twist", axis="bad", angle_degrees=10),
                 deform("region_taper", axis="y", scales=[1, 0]),
                 deform("region_bend", axis="y", bend_axis="x", angle_degrees=1e-300),
                 deform("region_bend", axis="y", bend_axis="y", angle_degrees=30)]
        for op in cases:
            with self.subTest(op=op), self.assertRaises(ValueError):
                apply(plate() if op["kind"].startswith("face_") else column(), [op])

    def test_write_bounds_and_noop_are_rejected(self):
        with self.assertRaisesRegex(ValueError, "write_bounds"):
            apply(plate(), [surface(distance=2, write_bounds=dict(lo=[8, 7, 8], hi=[12, 8, 12]))])
        with self.assertRaises(ValueError): apply(column(), [deform(factors=[1, 1, 1])])

    def test_sequential_operations_reselect_from_updated_geometry(self):
        model = plate(); original = deepcopy(model.blocks)
        ops = [surface(distance=1), surface(distance=1, face=face(seed=(10, 8, 10), hi=[14, 8, 14]))]
        after, _, _ = apply(model, ops)
        self.assertEqual("minecraft:stone_bricks", after.get((10, 9, 10)))
        self.assertEqual(original, model.blocks)


def fixture(folder):
    model = Volume((16, 12, 16)); model.box((0, 0, 0), (15, 11, 15), "stone_bricks")
    model.box((1, 1, 1), (14, 10, 14), "air")
    model.box((5, 1, 5), (9, 2, 9), "stone")
    walls = {p for p in model.blocks if p[0] in (0, 15) or p[2] in (0, 15)}
    source = folder / "source.master.json.gz"; save_master(source, model, walls)
    context = folder / "coordinates.json"
    data = dict(mode="standalone", openings=[], start=[2.5, 1, 2.5], targets={"exit": [12.5, 1, 2.5]},
                interior_probes=[[2, 3, 2]], protected_boxes=[dict(lo=[0, 0, 0], hi=[0, 11, 15])],
                cameras=[dict(role="whole", eye=[26, 22, -20], target=[8, 3, 8],
                              cuts=[dict(axis="y", position=10, removed_side="above")]),
                         dict(role="entry", eye=[2.5, 2.62, 2.5], target=[8, 3, 8])])
    context.write_text(json.dumps(data), encoding="utf8")
    op = surface(distance=1, face=dict(lo=[5, 1, 5], hi=[9, 2, 9], seed=[7, 2, 7], normal="up"),
                 write_bounds=dict(lo=[5, 1, 5], hi=[9, 3, 9]))
    return dict(source=str(source), source_sha256=edit.digest(source), context=str(context),
                context_sha256=edit.digest(context), max_changed_blocks=100, operations=[op])


@unittest.skipUnless(ENGINE_AVAILABLE, "optional local nbtcreator-workspace engine not installed")
class PipelineTest(unittest.TestCase):
    def compile_cli(self, folder, req):
        path = folder / "request.json"; path.write_text(json.dumps(req), encoding="utf8")
        out = folder / "compiled"
        cmd = [sys.executable, "-B", str(SCRIPT), "edit-compile", "--request", str(path), "--output", str(out)]
        result = subprocess.run(cmd, capture_output=True, text=True, encoding="utf8")
        self.assertEqual(0, result.returncode, result.stderr)
        return out, cmd

    def test_cli_preview_validate_and_explicit_export_gate(self):
        from nbt_detail_control import create_review, apply_approved
        from nbt_refine import record_user_approval
        from nbt_standalone_delivery import verify_standalone
        with tempfile.TemporaryDirectory(prefix="shape-edit-fixture-") as temp:
            folder = Path(temp); req = fixture(folder)
            out, cmd = self.compile_cli(folder, req)
            control = json.loads((out / "control-request.json").read_text(encoding="utf8"))
            self.assertFalse(list(out.glob("*.nbt")))
            self.assertNotEqual(0, subprocess.run(cmd, capture_output=True).returncode)
            preview = edit.run_bound(out, "preview", folder / "preview")
            check = edit.run_bound(out, "validate", folder / "check", preview["snapshot"])
            self.assertTrue(check["passed"], check)
            plan = edit.run_bound(out, "plan", folder / "plan")
            self.assertEqual("planned", plan["status"])
            review = folder / "review"; create_review(control, review)
            with self.assertRaises(PermissionError):
                apply_approved(control, plan["bundle"], review, folder / "denied")
            self.assertFalse((folder / "denied").exists())
            # Synthetic fixture receipt only, following the engine's own regression pattern.
            record_user_approval(review, "SYNTHETIC SHAPE EDIT FIXTURE ONLY", True)
            result = apply_approved(control, plan["bundle"], review, folder / "revision")
            self.assertEqual(25, result["changed_blocks"])
            verify_standalone(folder / "revision")
            actual, _ = read_master(folder / "revision/refined.master.json.gz")
            self.assertEqual("minecraft:stone", actual.get((7, 3, 7)))
            self.assertEqual(req["source_sha256"], edit.digest(req["source"]))

    def test_stale_source_context_and_compiled_settings_are_refused(self):
        for field in ("source", "context", "compiled"):
            with self.subTest(field=field), tempfile.TemporaryDirectory() as temp:
                folder = Path(temp); req = fixture(folder); out, _ = self.compile_cli(folder, req)
                path = out / "control-request.json" if field == "compiled" else Path(req[field])
                if field == "compiled":
                    data = json.loads(path.read_text(encoding="utf8")); data["settings"]["max_changed_blocks"] += 1
                    path.write_text(json.dumps(data), encoding="utf8")
                else: path.write_bytes(path.read_bytes() + b" ")
                with self.assertRaises(ValueError): edit.run_bound(out, "preview", folder / "no-output")
                self.assertFalse((folder / "no-output").exists())

    def test_bound_compiler_checks_source_context_and_protected_regions(self):
        with tempfile.TemporaryDirectory() as temp:
            req = fixture(Path(temp))
            for field in ("source_sha256", "context_sha256"):
                bad = dict(req, **{field: "0"*64})
                with self.assertRaises(ValueError): edit.compile_bound(bad)
            bad = deepcopy(req)
            bad["operations"][0]["face"] = dict(lo=[0, 0, 0], hi=[0, 11, 15], seed=[0, 5, 5], normal="west")
            bad["operations"][0]["distance"] = -1
            bad["operations"][0]["write_bounds"] = dict(lo=[0, 0, 0], hi=[15, 11, 15])
            with self.assertRaises(ValueError): edit.compile_bound(bad)


class StandaloneContractTest(unittest.TestCase):
    def test_capability_discovery_needs_no_engine_or_third_party_imports(self):
        # A copied CLI has no neighbouring workspace or engine. Discovery must still work.
        with tempfile.TemporaryDirectory() as temp:
            script = Path(temp) / "shape_edit.py"
            script.write_bytes(SCRIPT.read_bytes())
            result = subprocess.run([sys.executable, "-I", "-B", str(script), "capabilities"],
                                    capture_output=True, text=True, encoding="utf8")
            self.assertEqual(0, result.returncode, result.stderr)
            data = json.loads(result.stdout)
            self.assertEqual(7, len(data["tools"]))
            self.assertFalse(data["asset_written"])
            self.assertIn("request_schema", data)


if __name__ == "__main__":
    unittest.main()
