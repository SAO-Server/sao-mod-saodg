#version 150

// Ground decal for combat cues. "local" is the attack frame in blocks: x to the right of the facing, y forward.
// zoneDistance must stay identical to AttackZone#distance: the drawn edge is the edge the server tests. Noise may tear
// the surface and whatever flies off it, never that edge.
// Output is premultiplied, so one pass can both tint dark floors and glow over bright ones.
// ZonePainter draws the same cues from vanilla geometry for shader packs; keep shape, timing and edge in step.

uniform vec4 ColorModulator;
uniform vec4 Zone;    // shape (0 circle, 1 cone, 2 lane), extent, width, mode
uniform vec4 Timing;  // progress 0..1, opacity, seconds, pattern (1 cells: can be interrupted, 0 bands: cannot, 2 loose threads of light: a boss is gone, 3 hairlines: nothing to answer).
                      // Broken floor has no pattern: there it is how many ticks the blow took to run down its lane
uniform vec4 Age;     // ticks since this mode began, seed, direction of the sign's top
uniform vec4 Mark;    // where the sign on a warning lies, half its height, which one: 1 shield, 2 arrows to both sides, 3 bolt; see WarningMark
uniform vec4 Tint;
uniform vec4 Hot;     // rgb, flash strength

in vec2 local;
in vec4 shade;

out vec4 fragColor;

const int WINDUP = 0, IMPACT = 1, DASH = 2, BREAK = 3, ARRIVAL = 4, SHOCKWAVE = 5, SHELL = 6, SCAR = 7;
const vec3 WHITE_HOT = vec3(1.0, 0.95, 0.84);
/** The colour of a warning burns for the first two ticks of a blow and is gone right after: the floor is safe again, and has to look it. */
float alight(float since) { return 1.0 - smoothstep(1.7, 2.5, since); }

float zoneDistance(vec2 p) {
    p.x = abs(p.x);
    if (Zone.x < 0.5) { return length(p) - Zone.y; }
    if (Zone.x > 1.5) {
        vec2 q = vec2(p.x - Zone.z, abs(p.y - Zone.y * 0.5) - Zone.y * 0.5);
        return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0);
    }
    vec2 side = vec2(sin(Zone.z), cos(Zone.z));
    float edge = length(p - side * clamp(dot(p, side), 0.0, Zone.y));
    return max(length(p) - Zone.y, edge * sign(side.y * p.x - side.x * p.y));
}

float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
float fbm(vec2 p) {
    float sum = 0.0, weight = 0.5;
    for (int i = 0; i < 4; i++) { sum += weight * noise(p); p = p * 2.03 + 17.3; weight *= 0.5; }
    return sum / 0.9375;
}
/** Thin bright filaments where two noise fields cross, as in molten metal. */
float veins(vec2 p) {
    float a = 1.0 - abs(noise(p) * 2.0 - 1.0), b = 1.0 - abs(noise(p * 2.1 + 9.2) * 2.0 - 1.0);
    return a * a * a * 0.75 + b * b * b * a * 0.75;
}
vec2 turn(vec2 p, float angle) { float s = sin(angle), c = cos(angle); return vec2(c * p.x - s * p.y, s * p.x + c * p.y); }

// xy: cell id, z: distance to the nearest cell wall, for cells one unit wide.
vec3 cells(vec2 p) {
    const vec2 size = vec2(1.0, 1.7320508);
    vec4 center = floor(vec4(p, p - vec2(0.5, 0.8660254)) / size.xyxy) + 0.5;
    vec4 offset = vec4(p - center.xy * size, p - vec2(0.5, 0.8660254) - center.zw * size);
    bool first = dot(offset.xy, offset.xy) < dot(offset.zw, offset.zw);
    vec2 q = abs(first ? offset.xy : offset.zw);
    return vec3(first ? center.xy : center.zw + 100.0, 0.5 - max(dot(q, size * 0.5), q.x));
}
/** Irregular plates. x: distance to the nearest seam, yz: which plate. */
vec3 plates(vec2 p) {
    vec2 cell = floor(p), f = fract(p), id = cell;
    float near = 8.0, next = 8.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec2 o = vec2(float(x), float(y)), r = o + vec2(hash(cell + o), hash(cell + o + 57.1)) - f;
        float d = dot(r, r);
        if (d < near) { next = near; near = d; id = cell + o; } else if (d < next) { next = d; }
    }
    return vec3(sqrt(next) - sqrt(near), id);
}
/** Straight pieces with corners between them. Stone breaks like this; smooth noise would grow roots. */
float bend(float x, float seed) { float i = floor(x); return mix(hash(vec2(i, seed)), hash(vec2(i + 1.0, seed)), x - i) - 0.5; }
/** Cracks running out from the blow, some of them forked: x how open, y how far along its own length. */
vec2 spokes(vec2 p, float radius, float reach, float seed) {
    vec2 best = vec2(0.0, 1.0);
    float around = atan(p.x, p.y);
    for (int i = 0; i < 10; i++) {
        float n = float(i), length = reach * (0.50 + 0.50 * hash(vec2(n, seed))), chips = 0.45 + 1.1 * hash(vec2(floor(radius * 7.0), n + seed));
        float at = (n + hash(vec2(seed, n)) * 0.8) * 0.6283185 + bend(radius * 1.7 + n * 7.0, seed) * 1.25 / (0.6 + radius * 0.5) + bend(radius * 5.5 + n * 3.0, seed + 5.0) * 0.22 / (0.4 + radius);
        float from = length * (0.28 + 0.30 * hash(vec2(n + 3.0, seed))), way = hash(vec2(n + 9.0, seed)) - 0.5;
        for (int fork = 0; fork < 2; fork++) {
            if (fork == 1 && radius < from) { continue; }
            float off = around - at - (fork == 1 ? sign(way) * (radius - from) * 0.75 / max(radius, 0.1) : 0.0); off = abs(off - 6.2831853 * floor(off / 6.2831853 + 0.5)) * radius;
            float left = fork == 1 ? 1.0 - (radius - from) / (length * (0.15 + 0.7 * abs(way))) : 1.0 - radius / length, wide = (0.018 + (fork == 1 ? 0.05 : 0.10) * max(left, 0.0)) * chips;
            float open = (1.0 - smoothstep(wide * 0.6, wide + 0.012, off)) * step(0.0, left);
            if (open > best.x) { best = vec2(open, radius / length); }
        }
    }
    return best;
}
/** Distance to a convex quad, negative inside. */
float flank(vec2 p, vec2 a, vec2 b) { return dot(p - a, vec2(b.y - a.y, a.x - b.x)) / length(b - a); }
float quad(vec2 p, vec2 a, vec2 b, vec2 c, vec2 d) {
    float way = sign((b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x));
    return max(max(way * flank(p, a, b), way * flank(p, b, c)), max(way * flank(p, c, d), way * flank(p, d, a)));
}
/** Distance to the sign in blocks. The glyphs are those of WarningMark. */
float glyph(vec2 at) {
    vec2 up = Age.zw, q = vec2(at.x - Mark.x, at.y - Mark.y);
    if (Mark.w < 1.5) {
        vec2 p = vec2(abs(dot(q, vec2(up.y, -up.x))), dot(q, up) / 1.55) / Mark.z;
        float rim = max(max(0.09 - p.x, p.x - 0.82), max(flank(p, vec2(0.82, 0.78), vec2(0.09, 0.98)), max(flank(p, vec2(0.54, -0.56), vec2(0.82, 0.0)), flank(p, vec2(0.09, -1.0), vec2(0.54, -0.56)))));
        return rim * Mark.z;
    }
    if (Mark.w < 2.5) {
        // Pairs of arrows down both sides of the lane, pointing out of it.
        float gap = Mark.z * 3.3, count = max(1.0, floor(Zone.y / gap)), start = (Zone.y - count * gap) * 0.5, slot = clamp(floor((at.y - start) / gap), 0.0, count - 1.0);
        vec2 p = vec2(abs(at.x) - Mark.x, at.y - start - (slot + 0.5) * gap) / Mark.z;
        float u = p.x + 0.64 * abs(p.y);
        return max(abs(p.y) - 0.86, min(abs(u + 0.165) - 0.235, abs(u - 0.715) - 0.235) * 0.84) * Mark.z;
    }
    vec2 p = vec2(dot(q, vec2(up.y, -up.x)), dot(q, up) / 1.55) / Mark.z;
    return min(quad(p, vec2(0.34, 1.0), vec2(-0.66, -0.14), vec2(0.06, -0.14), vec2(0.16, 0.18)), quad(p, vec2(0.66, 0.18), vec2(0.04, 0.18), vec2(-0.06, -0.14), vec2(-0.34, -1.0))) * Mark.z;
}
/** A ring of light no thicker than a thread, worn through in places. It has no surface and leaves the floor as it is. */
float hairline(float off, vec2 direction, float seed, float worn) {
    float whole = smoothstep(worn, worn + 0.22, noise(direction * 3.4 + seed) * 0.7 + noise(direction * 11.0 + seed) * 0.3);
    return (exp(-abs(off) * 24.0) * 1.05 + exp(-abs(off) * 5.0) * 0.09) * whole;
}
float line(float offset, float width, float aa) { return 1.0 - smoothstep(width, width + aa, abs(offset)); }

/** Air and dirt pushed out by a blow: a broken bright front with streaks torn off behind it. */
vec2 wave(float behind, vec2 direction, float radius, float fade, float seed) {
    float uneven = fbm(direction * 4.5 + seed), wobble = (fbm(direction * 9.0 + seed + Age.x * 0.05) - 0.5) * 0.55;
    float at = behind + wobble;
    float front = exp(-abs(at) * 4.8) * smoothstep(0.34, 0.80, uneven + fade * 0.18) * 1.25;
    float streak = noise(vec2(dot(direction, vec2(41.0, 17.0)), radius * 0.35) + seed) * 0.6 + noise(direction * 34.0 + radius * 0.25) * 0.4;
    float torn = at > 0.0 ? smoothstep(0.42 + at * 0.16, 0.80 + at * 0.10, streak + uneven * 0.25) * exp(-at * 0.95) : 0.0;
    return vec2(front, torn);
}

/** Share of its time a charge needs for this share of its way: it gathers speed over the first half. See SentinelCharge. */
float reached(float way) { return way < 0.3333 ? sqrt(way * 0.75) : way * 0.75 + 0.25; }

void main() {
    int mode = int(Zone.w + 0.5);
    float progress = Timing.x, seconds = Timing.z, flash = Hot.a, seed = Age.y;
    float d = zoneDistance(local);
    // Never thinner than a pixel, never so blurred at grazing angles that the edge disappears.
    float aa = clamp(fwidth(d) * 1.2, 0.004, 0.18);
    float inside = 1.0 - smoothstep(-aa, aa, d);
    float radius = length(local);
    vec2 direction = local / max(radius, 0.001);
    float swept = Zone.x > 1.5 ? local.y / Zone.y : radius / Zone.y;
    vec2 outward = Zone.x > 1.5 ? vec2(0.0, 1.0) : direction;

    vec3 hex = cells(local / 0.62);
    float hexLine = line(hex.z, 0.018, clamp(fwidth(local.x) + fwidth(local.y), 0.02, 0.35)) * (1.0 - smoothstep(0.12, 0.45, fwidth(local.y) + fwidth(local.x)));

    vec3 color = Tint.rgb;
    float body = 0.0;   // covers the floor
    float light = 0.0;  // adds to it; above 1 it turns white-hot
    float ink = 0.0;    // darkens it: light alone disappears on sand, snow and quartz
    float pale = 0.0;   // broken stone that leans to the sky, never a light of its own

    float outline = (1.0 - inside) * (1.0 - smoothstep(0.09, 0.13 + aa, d)) * 0.72 + (1.0 - inside) * exp(-max(d, 0.0) * 6.0) * 0.30;

    // Ahead of a charging body the lane is still a warning, and stays exactly the one it was in its last tick.
    bool charge = mode == DASH; float passed = progress; if (charge) { progress = 1.0; }
    if (mode == WINDUP || charge) {
        // Anyone who cannot tell the colours apart still sees a sign, and an edge that is whole, striped or dashed.
        bool leave = Mark.w > 1.5 && Mark.w < 2.5, stop = Mark.w > 2.5;
        float off = glyph(local), blur = clamp(fwidth(off) * 1.1, 0.006, 0.12), shown = (1.0 - smoothstep(-blur, blur, off)) * inside, shadow = (1.0 - smoothstep(0.03, 0.13 + blur, off)) * inside;
        float slope = (abs(local.x) + local.y) * 1.25, tape = smoothstep(0.0, 0.08 + fwidth(slope), abs(fract(slope) - 0.5) - 0.23);
        float band = leave ? smoothstep(-0.36 - aa, -0.36, d) * (1.0 - smoothstep(-0.11, -0.11 + aa, d)) * inside : 0.0;
        float around = Zone.x > 1.5 ? local.x + local.y : atan(local.x, local.y) * Zone.y, dash = stop ? line(d + 0.27, 0.035, aa) * smoothstep(0.0, 0.10, abs(fract(around * 1.05) - 0.5) - 0.16) * inside : 0.0;
        // Brightens steadily to the hit. A pulse would flicker, and says nothing the sweep does not.
        float rise = progress * progress;
        // The last ticks have to be seen coming: the edge grows broad and bright towards the blow, in the colour it always had.
        float due = smoothstep(0.82, 1.0, progress);
        shown *= Tint.a;
        shadow *= Tint.a;
        // The surface churns outwards from the attacker, as if the floor were heating up.
        // In a cone or lane it is drawn out along the way the weapon will travel.
        vec2 grain = Zone.x > 1.5 ? vec2(local.x * 2.3, local.y * 0.50) : Zone.x > 0.5 ? vec2(atan(local.x, local.y) * 5.5, radius * 0.55) : local;
        float churn, hot; vec2 warp;
        if (Zone.x > 0.5) {
            vec2 q = grain * 0.95 + seed, forth = vec2(0.0, seconds); warp = vec2(fbm(q - seconds * 0.35), fbm(q + 5.2 + seconds * 0.28));
            churn = fbm(q * 1.15 + warp * 1.6 - forth * 0.55); hot = veins(grain * 1.35 + warp * 1.1 - forth * 0.9 + seed);
        } else {
            // A disc swells from its middle: two copies grow in turn and hand over while one of them starts again.
            float beat = Age.x * 0.022, first = fract(beat), second = fract(beat + 0.5), share = abs(first * 2.0 - 1.0);
            vec2 one = local * exp(-first * 0.75) + seed + floor(beat) * 7.3, two = local * exp(-second * 0.75) + seed + 40.0 + floor(beat + 0.5) * 7.3;
            warp = vec2(fbm(local * 0.95 + seed - seconds * 0.35), fbm(local * 0.95 + seed + 5.2 + seconds * 0.28));
            churn = mix(fbm(one * 1.1 + warp * 1.6), fbm(two * 1.1 + warp * 1.6), share); hot = mix(veins(one * 1.35 + warp * 1.1), veins(two * 1.35 + warp * 1.1), share);
            // The floor starts to give way under a blow that cannot be stopped.
            if (Timing.w < 0.5) { vec2 crack = spokes(local, radius, Zone.y * progress * 1.05, seed); hot = max(hot, crack.x * (1.5 - 0.7 * crack.y)); }
        }
        color = mix(Tint.rgb * 0.92, Hot.rgb, clamp(rise * 0.7 + churn * 0.35, 0.0, 1.0));
        float ragged = progress + (churn - 0.5) * 0.10 * (1.0 - rise);
        float filled = 1.0 - smoothstep(ragged - 0.015, ragged + 0.015, swept);
        float gap = (ragged - swept) * Zone.y, front = (gap > 0.0 ? exp(-gap * 2.6) : exp(gap * 11.0)) * step(0.001, progress);
        float bands;
        if (Timing.w > 0.5) { bands = hexLine * (0.7 + 0.9 * hash(hex.xy + floor(seconds * 2.0 + hash(hex.yx) * 4.0))); }
        else if (Zone.x > 1.5) { bands = smoothstep(0.35, 0.0, abs(fract((local.y + abs(local.x) * 0.8) * 1.1 - seconds * 1.6) - 0.5)) * (0.15 + 0.5 * churn); }
        else { bands = smoothstep(0.30, 0.0, abs(fract(radius * 1.1 - seconds * 1.2 + warp.x * 1.6) - 0.5)) * 0.35 * smoothstep(0.35, 0.8, churn); }
        float edge = line(d + 0.05, 0.035, aa), run = noise(local * 2.4 - seconds * 1.7 + seed);
        body = inside * (0.15 + 0.20 * filled + 0.14 * rise) * (0.55 + 0.9 * churn);
        light = inside * (bands * (0.26 + 0.5 * filled) + hot * (0.10 + (0.42 + 0.30 * rise) * filled) + front * (0.35 + 0.9 * churn)
                + exp(d * 3.2) * (0.22 + 0.16 * rise) * (0.5 + run) + 0.10 * rise)
                + edge * (0.85 + 0.55 * run + (1.0 - Tint.a) * due * 0.42) + due * inside * ((1.0 - smoothstep(0.16, 0.28 + aa, -d)) * 0.65 + exp(d * 3.0) * 0.10)
                // Short licks of heat over the edge; the line itself never moves.
                + (1.0 - inside) * smoothstep(0.0, 0.30, 0.34 * fbm(local * 3.1 + vec2(seconds * 1.3, -seconds * 1.1) + seed) - d * 0.75) * (0.20 + 0.45 * rise);
        // Keep the stone visible through the cone. Preserve the bright boundary and the
        // shield, and retain the dimmer interior when flash is reduced.
        if (Zone.x == 1.0 && Mark.w < 1.5) {
            float quiet = (1.0 - 0.42 * flash) * smoothstep(0.12, 0.48, -d);
            body *= 1.0 - 0.52 * quiet;
            light *= 1.0 - 0.64 * quiet;
        }
        ink = max(outline, max(shadow * 0.62, band * (1.0 - tape) * 0.60));
        light = mix(light * (1.0 - shadow * 0.55), 1.15 + 0.35 * rise, shown);
        light = mix(light, 0.95 + 0.25 * rise, band * tape); light = mix(light, 0.12, band * (1.0 - tape));
        light = max(light, dash * 1.1); body = mix(body, 0.0, shadow * (1.0 - shown) * 0.6);
        color = mix(color, mix(Hot.rgb, vec3(1.0), 0.55), shown);
        if (Zone.x == 1.0 && Mark.w < 1.5) {
            // Keep a dark seam between the two faces, even where the moving gold front passes underneath.
            float rim = (1.0 - smoothstep(0.075 * Mark.z, 0.135 * Mark.z + blur, off)) * inside * Tint.a;
            float bevel = smoothstep(-0.14 * Mark.z - blur, -0.07 * Mark.z, off) * shown;
            ink = max(ink, rim * 0.94);
            float recess = rim * (1.0 - shown);
            body *= 1.0 - recess;
            light *= 1.0 - 0.90 * recess;
            color = mix(color, Tint.rgb * 0.76, bevel);
        }
        if (charge) {
            // The body eats it: colour and signs end at its feet, two ticks behind it there is only broken floor.
            float gap = (passed - swept) * Zone.y, smoke = fbm(vec2(local.x * 2.6, local.y * 0.8 - seconds * 5.0) + seed), ahead = 1.0 - smoothstep(-0.12, 0.22, gap + (smoke - 0.5) * 0.45);
            float near = step(0.0, gap) * exp(-max(gap, 0.0) * 1.1), eaten = near * smoothstep(gap / Zone.y * 1.25 - 0.10, gap / Zone.y * 1.25 + 0.22, smoke);
            // A bow wave: the middle runs ahead of the sides.
            float bow = gap - abs(local.x) * 0.55 + (smoke - 0.5) * 0.5, front = bow > 0.0 ? exp(-bow * 2.2) : exp(bow * 8.0);
            body = body * ahead + inside * 0.42 * eaten * (0.5 + smoke); ink = ink * ahead + outline * near * 0.6;
            light = light * ahead + inside * (eaten * (0.45 + 0.75 * smoke) + front * (0.5 + 0.9 * smoke)) + line(d + 0.05, 0.035, aa) * 0.6 * near;
        }
    } else if (mode == IMPACT) {
        float fade = 1.0 - progress, burst = exp(-Age.x * 0.75), hot = alight(Age.x);
        // The filled zone is the warning. The blow breaks it: within two ticks its light has run off the plates into the seams
        // between them, the same plates the scar underneath leaves standing. Kept filled, a landed blow looks like one still to come.
        vec2 warp = local + (vec2(noise(local * 1.9 + seed), noise(local * 1.9 + seed + 31.0)) - 0.5) * 0.55;
        vec3 plate = plates(warp * 1.15 + seed); float shrink = exp(-Age.x * 1.7), wide = 0.045 + 0.42 * shrink, worn = fbm(local * 1.7 + seed);
        bool charged = Timing.w > 0.5 && Timing.w < 1.5;
        float seams = charged ? 1.0 - smoothstep(wide * 0.25, wide * 0.75, hex.z + (noise(local * 8.0 + seed) - 0.5) * 0.05) : max(1.0 - smoothstep(wide * 0.45, wide, plate.x), (1.0 - smoothstep(0.02, 0.06 + 0.25 * shrink, plates(warp * 2.7 + seed + 4.0).x)) * burst * 0.8);
        // Seams go out from the far side inwards, and not all of them at once.
        float hold = smoothstep(Age.x * 0.13 - 0.12, Age.x * 0.13 + 0.10, 0.20 + 0.65 * worn * (1.15 - 0.55 * swept)) * exp(-Age.x * 0.16);
        // What stays longest is a torn piece of the edge, still exactly where the zone ended.
        float rag = smoothstep(Age.x * 0.055, Age.x * 0.055 + 0.24, noise(local * 2.3 + seed) * 0.62 + noise(local * 6.5 - seed) * 0.38 - 0.16) * exp(-Age.x * 0.20);
        float travel = (1.0 - fade * fade * fade) * min(1.5, Zone.y * 0.28);
        // A slam pushes air out all around; a swing or a thrust only ahead of the weapon.
        vec2 ring = wave(travel - d, Zone.x > 1.5 ? normalize(vec2(local.x / Zone.z * 0.6, 1.0)) : outward, radius, fade, seed) * fade * (Zone.x > 0.5 ? smoothstep(0.80, 1.02, swept) : 1.0);
        float drawn = noise(vec2(Zone.x > 1.5 ? local.x * 9.0 : atan(local.x, local.y) * 17.0, swept * 2.2 - Age.x * 0.35 + seed));
        float torn = Zone.x > 0.5 ? inside * smoothstep(min(0.60 + Age.x * 0.04, 0.80), 0.92, drawn) * exp(-Age.x * 0.30) * smoothstep(0.0, 0.25, swept) : 0.0;
        float core = exp(-swept * 2.4), rays = pow(noise(direction * 11.0 + seed), 2.0);
        color = Hot.rgb;
        body = (inside * seams * hold * 0.30 + ring.y * 0.22) * hot;
        light = hot * (inside * (seams * hold * (0.35 + 0.65 * flash) * (0.55 + 0.75 * core) + burst * flash * core * (0.12 + 2.0 * rays))
                + ring.x * 1.05 + ring.y * 0.42 + inside * hexLine * exp(-Age.x * 0.7) * 0.5 * step(0.5, Timing.w)
                + (line(d + 0.06, 0.055, aa) + inside * exp(d * 4.0) * 0.45) * rag + torn * 0.8);
        // The plates themselves go dark at once, each at its own angle: this is what makes the blow heavy on a bright floor.
        ink = max(max(outline * exp(-Age.x * 0.8), (ring.x * 0.5 + ring.y * 0.3) * 0.7), inside * (1.0 - seams) * (0.20 + 0.30 * hash((charged ? hex.xy : plate.yz) + seed)) * exp(-Age.x * 0.30));
    } else if (mode == SCAR && Timing.w < -0.5) {
        // A discharge breaks nothing. The cell walls it ran along are burnt in, glow out in its own colour and close again.
        float left = Timing.y, worn = fbm(local * 1.7 + seed), core = exp(-swept * 1.5), rough = noise(local * 9.0 + seed);
        float heat = max(alight(Age.x), 0.55 * exp(-Age.x * 0.10)) * (0.55 + 0.9 * noise(local * 2.3 + seed)), holds = smoothstep(1.0 - left - 0.16, 1.0 - left + 0.10, 0.18 + 0.52 * worn + 0.42 * (1.0 - swept));
        float wide = (0.030 + 0.055 * core) * step(swept, progress), seam = (1.0 - smoothstep(wide * 0.5, wide + 0.02, hex.z + (rough - 0.5) * 0.035)) * step(0.001, wide) * smoothstep(0.16, 0.48, worn + 0.38 * core);
        color = mix(Tint.rgb, Hot.rgb, clamp(heat * 1.5, 0.0, 1.0));
        light = inside * (seam * heat * 1.8 + exp(-hex.z * 8.0) * heat * 0.45 * core) * holds * (0.35 + 0.65 * flash);
        ink = inside * holds * max(seam * 0.85, (1.0 - smoothstep(0.10, 0.80, swept + (worn - 0.5) * 0.7)) * 0.42);
    } else if (mode == SCAR) {
        // Broken stone: a burnt patch with ragged edges, cracks that glow while hot, plates left standing at angles.
        // It is torn open over the whole width of the blow, darker than any warning, so everyone still sees where it hit.
        float since = Age.x - Timing.w * reached(clamp(swept, 0.0, 1.0)), open = progress, heat = max(alight(since), 0.34 * exp(-since * 0.14)), reach = Zone.y * (Zone.x > 0.5 ? 0.92 : 0.96);
        vec2 warp = local + (vec2(noise(local * 1.9 + seed), noise(local * 1.9 + seed + 31.0)) - 0.5) * 0.55;
        float rough = fbm(local * 1.25 + seed), out0 = radius / Zone.y;
        float burnt = (1.0 - smoothstep(0.42, 0.98, out0 + (rough - 0.5) * 0.75)) * inside;
        vec3 plate = plates(warp * 1.15 + seed), small = plates(warp * 2.7 + seed + 4.0);
        float near = 1.0 - smoothstep(0.15, 0.85, out0 / max(open, 0.05));
        // Splinters along an edge a weapon has cut.
        vec2 crack = vec2(0.0, 1.0); float chip = 0.045 * noise(turn(local, 0.6) * 13.0 + seed) * noise(turn(local, 1.1) * 5.0 - seed);
        if (Zone.x < 0.5) { crack = spokes(local, radius, reach * open, seed); }
        else if (Zone.x > 1.5) {
            // A thrust or a charge ploughs furrows along the lane.
            float along = local.y / Zone.y;
            for (int i = 0; i < 3; i++) {
                float n = float(i), from = 0.06 + 0.16 * hash(vec2(n, seed)), to = 0.98 - 0.22 * hash(vec2(seed, n + 3.0)), span = clamp((along - from) / (to - from), 0.0, 1.0);
                float off = abs(local.x - (n - 1.0) * Zone.z * 0.50 * (0.8 + 0.4 * hash(vec2(n + 5.0, seed))) - bend(local.y * 0.8 + n * 9.0, seed) * Zone.z * 0.22 - bend(local.y * 4.5, n + seed) * 0.06);
                float wide = (n == 1.0 ? 0.115 : 0.07) * pow(span * (1.0 - span) * 4.0, 0.6) * (0.60 + 0.65 * noise(vec2(local.y * 1.7, n + seed))) - chip;
                float cut = step(0.004, wide) * (1.0 - smoothstep(wide * 0.5, wide + 0.01, off)) * step(0.001, span) * step(span, 0.999) * step(along, open);
                if (cut > crack.x) { crack = vec2(cut, 0.25 + 0.5 * along); }
            }
            near = exp(-abs(local.x) / Zone.z * 1.7) * smoothstep(0.02, 0.25, along) * smoothstep(1.0, 0.80, along) * smoothstep(0.0, 0.08, open - along * 0.92);
            burnt = near * smoothstep(0.26, 0.60, rough) * inside; out0 = along * 0.7 + abs(local.x) / Zone.z * 0.3;
        } else {
            // A swung weapon leaves gouges along its arc instead of cracks from one point.
            float around = atan(local.x, local.y), swung = clamp((Zone.z - around) / (2.0 * Zone.z), 0.0, 1.0);
            for (int i = 0; i < 3; i++) {
                float n = float(i), span = 1.0 - abs(around) / (Zone.z * (0.86 - n * 0.09));
                float off = abs(radius - Zone.y * (0.52 + n * 0.16) - (noise(vec2(around * 2.2 + n * 9.0, seed)) - 0.5) * 0.26 - bend(around * Zone.y * 1.1 + n * 5.0, seed) * 0.12);
                float wide = 0.115 * pow(max(span, 0.0), 0.75) * (0.55 + 0.75 * noise(vec2(around * Zone.y * 1.6, n + seed))) - chip;
                float cut = step(0.004, wide) * (1.0 - smoothstep(wide * 0.5, wide + 0.01, off)) * step(0.0, span) * step(swung, open);
                if (cut > crack.x) { crack = vec2(cut, 0.25 + 0.5 * swung); }
            }
            near = exp(-abs(radius - Zone.y * 0.68) * 2.0) * smoothstep(1.0, 0.75, abs(around) / Zone.z) * open;
            burnt = near * smoothstep(0.30, 0.62, rough) * inside;
        }
        float left = Timing.y, lot = hash(plate.yz + seed), opened = smoothstep(0.0, 0.08, open - swept * 0.92);
        float width = smoothstep(0.0, 0.32, left - 0.26 + 0.34 * (rough - 0.5) + 0.12 * swept) * smoothstep(0.02, 0.16, (lot - 0.62) * 0.34 - d) * opened;
        float torn = max(near, width * (0.62 + 0.38 * step(0.35, hash(plate.yz + seed + 11.0))));
        float seam = (1.0 - smoothstep(0.02, 0.055 + 0.05 * torn, plate.x)) * torn + (1.0 - smoothstep(0.02, 0.07, small.x)) * smoothstep(0.45, 1.0, near) * 0.8;
        float broken = clamp(max(crack.x, seam), 0.0, 1.0) * inside;
        // It does not dim as one picture: outer and thin parts close first.
        float holds = smoothstep(1.0 - left - 0.16, 1.0 - left + 0.10, 0.18 + 0.52 * rough + 0.42 * (1.0 - out0));
        float tilt = lot - 0.5, cooling = heat * (0.55 + 0.9 * noise(local * 2.3 + seed));
        // Cooling stone keeps the hue of the attack that broke it and only gets darker, down to black: see CombatPalette.embers.
        color = mix(Tint.rgb, Hot.rgb, clamp(cooling * 1.5, 0.0, 1.0));
        float glow = broken * cooling * (1.0 - 0.55 * crack.y) * 2.1 + exp(-min(plate.x, 1.0) * 9.0) * near * cooling * 0.55 * inside + burnt * smoothstep(0.60, 0.78, noise(turn(warp, 0.7) * 4.0 + seed) * 0.45 + noise(turn(warp, 1.9) * 13.0 - seed) * 0.55) * cooling * 0.7;
        light = glow * holds * (0.35 + 0.65 * flash);
        pale = max(tilt, 0.0) * 0.62 * torn * inside * (1.0 - broken);
        ink = max(max(max(burnt * (0.36 + 0.42 * rough), broken * 0.93), max(-tilt, 0.0) * 0.85 * near * inside) * holds, width * inside * (0.50 + 0.30 * (1.0 - lot) + 0.34 * (rough - 0.5)));
    } else if (mode == BREAK) {
        // The zone shatters like glass: plates catch the light at different angles and drop out one by one.
        float grain = noise(local * 3.4 + seed), left = hash(hex.xy + seed) * 0.72 + 0.28 - progress * 1.08 + (grain - 0.5) * 0.10;
        float alive = smoothstep(0.0, 0.05, left), dying = alive * (1.0 - smoothstep(0.0, 0.20, left)), tilt = hash(hex.yx + 7.0 + seed);
        float glint = smoothstep(0.10, 0.0, abs(fract((local.x + local.y * 0.6) * 0.35 + tilt - progress * 0.9) - 0.5));
        color = mix(Hot.rgb, Tint.rgb, smoothstep(0.0, 0.22, progress));
        // Good news, but quieter than a blow that lands.
        body = inside * alive * (0.05 + 0.17 * tilt);
        light = inside * alive * (hexLine * (0.28 + 0.42 * tilt) + 0.09 * tilt * tilt + glint * 0.16 * flash + exp(-hex.z * 9.0) * 0.10) + inside * dying * 0.5 * flash
                + line(d + 0.05, 0.035, aa) * 0.5 * (1.0 - progress) * smoothstep(progress - 0.1, progress + 0.2, noise(local * 1.6 + seed));
        ink = outline * (1.0 - progress) * 0.7 + inside * alive * (1.0 - tilt) * 0.22;
    } else if (mode == ARRIVAL && Timing.w > 2.5) {
        // Something important steps in. Two broken threads turn around it and rise with the light above them.
        float open = 1.0 - pow(1.0 - min(progress * 3.2, 1.0), 3.0), fade = 1.0 - smoothstep(0.55, 1.0, progress);
        color = mix(Tint.rgb, Hot.rgb, 0.4);
        light = (hairline(radius - Zone.y * 0.94 * open, turn(direction, seconds * 0.5), seed, 0.22) + hairline(radius - Zone.y * 0.62 * open, turn(direction, -seconds * 0.8), seed + 20.0, 0.36) * 0.7) * fade;
    } else if (mode == ARRIVAL) {
        // A tear in the floor: turning dark, a ragged burning lip, pulled shut from the outside.
        float open = 1.0 - pow(1.0 - min(progress * 3.2, 1.0), 3.0), close = smoothstep(0.42, 1.0, progress), size = open * (1.0 - 0.65 * close * close);
        float r = radius / Zone.y / max(size, 0.02);
        vec2 q = turn(local / Zone.y, (1.0 - min(r, 1.0)) * 3.4 + seconds * 2.6) * 2.3 + seed;
        float swirl = fbm(q + fbm(q * 1.4 - seconds * 0.4) * 1.1), lip = r - 0.86 + (fbm(turn(direction, seconds * 0.9) * 3.2 + seed) - 0.5) * 0.42;
        float within = 1.0 - smoothstep(-0.05, 0.06, lip), wisps = smoothstep(0.46, 0.78, swirl) * within;
        float strength = 1.0 - close * close;
        color = mix(Tint.rgb, Hot.rgb, 0.35 * wisps);
        body = within * 0.12 * strength;
        light = (exp(-abs(lip) * 13.0) * (0.55 + 1.1 * swirl) + wisps * (0.55 + 0.5 * r) + exp(-r * 4.5) * 0.7 * (1.0 - close)
                + smoothstep(0.55, 0.85, swirl) * exp(-max(lip, 0.0) * 5.0) * (1.0 - within) * 0.7) * strength;
        ink = within * (0.62 - 0.35 * wisps) * strength + (1.0 - within) * exp(-max(lip, 0.0) * 7.0) * 0.35 * strength;
    } else if (mode == SHOCKWAVE) {
        float fade = 1.0 - progress, front = Zone.y * (1.0 - fade * fade * fade);
        vec2 ring = wave(front - radius, direction, radius, fade, seed);
        color = Tint.rgb;
        if (Timing.w > 2.5) {
            // A change that hurts nobody: two threads run out over the floor and wear away.
            light = (hairline(front - radius, direction, seed, 0.16 + progress * 0.42) + hairline(front * 0.80 - radius, turn(direction, 1.0), seed + 11.0, 0.30 + progress * 0.42) * 0.6) * sqrt(fade);
            ring = vec2(0.0);
        } else if (Timing.w > 1.5) {
            // The end of a boss: threads of light that drift apart over a clear floor, so it can never be read as one more slam.
            for (int i = 0; i < 5; i++) {
                float n = float(i), swing = (fbm(direction * (1.6 + n * 0.35) + seed + n * 9.1 + seconds * 0.12) - 0.5) * (1.4 + 2.6 * progress);
                float lies = front * (1.0 - n * 0.085) + swing, whole = smoothstep(0.30 + progress * 0.35, 0.62 + progress * 0.35, noise(direction * (3.0 + n) + n * 17.0 + seed - seconds * 0.25));
                light += (exp(-abs(lies - radius) * 9.0) * 0.95 + exp(-abs(lies - radius) * 2.2) * 0.16) * whole * (1.0 - n * 0.13);
            }
            float behind = front - radius, dance = noise(local * 5.0 + seed + vec2(0.0, seconds * 0.5));
            light = (light + step(0.0, behind) * smoothstep(0.80, 0.97, dance) * exp(-behind * 0.45) * 1.6 + step(0.0, behind) * fbm(local * 0.9 + seed - seconds * 0.2) * exp(-behind * 0.9) * 0.35) * sqrt(fade);
        } else {
            float drift = 6.0 + Age.x * 0.09, churn = fbm(local * 1.1 + seed - direction * drift), behind = front - radius;
            float eaten = behind > 0.0 ? smoothstep(behind * 0.30 + progress * 0.35 - 0.15, behind * 0.30 + progress * 0.35 + 0.22, churn) : 0.0;
            body = eaten * fade * 0.34;
            light = ring.x * (0.5 + 0.7 * fade) + ring.y * fade * 0.8 + eaten * veins(local * 1.6 + seed - direction * drift * 1.4) * fade * 0.9;
        }
        ink = Timing.w > 1.5 ? 0.0 : ring.x * fade * 0.45;
        light *= 1.0 - smoothstep(Zone.y - 0.5, Zone.y, radius);
    } else {
        // Shell around a boss: plates of force that only show where energy runs through them, so it is never an even net.
        vec3 shell = cells(local);
        float wall = line(shell.z, 0.03, clamp(fwidth(local.y) * 1.5, 0.02, 0.3)), bevel = exp(-shell.z * 9.0), tilt = hash(shell.xy + 3.0);
        vec2 q = vec2(local.x * 0.9, local.y * 1.1); vec2 warp = vec2(fbm(q + seconds * 0.22), fbm(q + 7.7 - seconds * 0.30));
        float flow = fbm(q * 0.9 + warp * 1.5 - vec2(0.0, seconds * 0.55)), run = smoothstep(0.42, 0.74, flow), arc = veins(q * 1.1 + warp * 1.3 + vec2(seconds * 0.35, -seconds * 0.6));
        float sheen = smoothstep(0.30, 0.0, abs(fract(local.x * 0.11 + local.y * 0.2 + tilt * 0.35 - seconds * 0.12) - 0.5)), flick = step(0.93, hash(shell.xy + floor(seconds * 7.0)));
        // Keep the outline and cell walls. With reduced flashes, remove random 7 Hz sparks.
        flick *= step(1.0, flash);
        sheen *= flash;
        color = mix(Tint.rgb, vec3(1.0), wall * run * 0.35 + sheen * tilt * 0.35);
        // Grown plate by plate, from the floor up.
        float built = smoothstep(0.0, 0.12, Timing.x * 1.35 - (local.y * 0.10 + 0.45) - hash(shell.xy) * 0.25);
        built = max(built, step(0.999, Timing.x));
        // The body inside has to stay readable: in the middle only thin walls and passing gleams, the far side barely there.
        // The strength sits at the rim, where nobody stands.
        float rim = smoothstep(0.02, 0.85, shade.a), face = shade.g * mix(0.18, 1.0, shade.r) * (1.0 - rim) * 0.42;
        body = (rim * (0.20 + 0.40 * flow) + (0.03 + 0.08 * tilt + 0.05 * run) * face) * built;
        light = built * (rim * (0.35 + 1.05 * run + wall * 0.8 + arc * 0.6) + (wall * (0.22 + 0.95 * run) + bevel * 0.22 * tilt * run + arc * 0.30 + sheen * tilt * 0.24 + flick * 0.22 * (0.4 + bevel)) * face);
        ink = built * (1.0 - tilt) * 0.12 * face;
    }

    float opacity = (mode == SCAR ? 1.0 : Timing.y) * ColorModulator.a * (mode == SHELL ? 1.0 : shade.a);
    body = clamp(body, 0.0, 1.0) * opacity;
    light = max(light, 0.0) * opacity;
    pale = clamp(pale, 0.0, 1.0) * opacity;
    ink = max(clamp(ink, 0.0, 1.0) * opacity, pale);
    if (body + light + ink < 0.004) { discard; }
    // Mostly opaque light: purely additive colour turns white over a bright floor. The shell stays airy.
    float cover = clamp(body + light * (mode == SHELL ? 0.60 : 0.85), 0.0, 1.0);
    vec3 lit = color * (body + min(light, 1.0)) + mix(color, WHITE_HOT, 0.8) * max(light - 0.75, 0.0) * 0.9;
    if (mode == WINDUP || charge) {
        // Drawn straight onto the picture: clipped channel by channel, gold would turn lemon and cyan white.
        float high = max(lit.r, max(lit.g, lit.b));
        if (high > 1.0) { lit = mix(lit / high, vec3(1.0, 0.98, 0.92), clamp((high - 1.25) * 0.32, 0.0, 0.5)); }
    }
    fragColor = vec4((lit + vec3(0.30, 0.29, 0.31) * pale * (1.0 - cover)) * ColorModulator.rgb, cover + ink * (1.0 - cover));
}
