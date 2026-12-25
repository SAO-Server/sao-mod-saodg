#version 150

// Surface of everything in a fight that stands up from the floor. The geometry gives shape and base colour, "at" says where
// on the shape a pixel lies, and each material below tears, streaks or lights it. LightBrush lists what "at" means for each.
// Output is premultiplied: light and cover are separate, so the same shape glows at night and still reads over snow.

uniform vec4 ColorModulator;
uniform float GameTime;
// Set while GlowPass collects: the world's depth and its far plane. Far is 0 when shapes are drawn straight onto the picture.
uniform sampler2D SceneDepth;
uniform float Far;
// Living enemies in view space, half width in w; half heights apart. Clouds and fire thin out in front of them.
uniform int BodyCount;
uniform mat4 BodiesA;
uniform mat4 BodiesB;
uniform vec4 TallA;
uniform vec4 TallB;
uniform vec3 Up;

in vec4 shade;
in vec2 at;
in vec3 place; // in view space
flat in int material;
flat in float seed;

out vec4 fragColor;

const int BLADE = 1, STREAK = 2, RING = 3, POOL = 4, BEAM = 5, FLAME = 6, RAYS = 7, FACET = 8, ORB = 9, DUST = 10, AURA = 11, VOID = 12, SWIRL = 13, SPIKE = 14;
const vec3 WHITE_HOT = vec3(1.0, 0.96, 0.88);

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
float eye(float depth) { return 0.05 * Far / (Far - depth * (Far - 0.05)); }
/** 0 where a shape touches the world behind it, 1 from "reach" blocks in front of it, so nothing ends in a cut line. */
float soft(float reach) {
    if (Far <= 0.0) { return 1.0; }
    return smoothstep(0.0, 1.0, (eye(texelFetch(SceneDepth, ivec2(gl_FragCoord.xy), 0).r) - eye(gl_FragCoord.z)) / reach);
}
/** What is left of a cloud or flame here: all of it, or a sixth in front of someone alive, which leaves about two fifths of a wall of clouds. SightLines#left is the same. */
float sight() {
    float far = length(place), hidden = 0.0;
    vec3 way = place / max(far, 0.01);
    for (int i = 0; i < BodyCount; i++) {
        vec4 body = i < 4 ? BodiesA[i] : BodiesB[i - 4];
        float tall = i < 4 ? TallA[i] : TallB[i - 4], along = dot(body.xyz, way);
        vec3 off = body.xyz - way * along;
        float rise = dot(off, Up), size = length(vec2(length(off - Up * rise) / body.w, rise / tall));
        hidden = max(hidden, (1.0 - smoothstep(0.85, 1.55, size)) * smoothstep(0.0, 0.7, along - far + body.w * 0.3));
    }
    return 1.0 - 0.84 * hidden;
}
/** Colour of a flame by its heat: dark and saturated at the rim, its own hue in between, nearly white inside. */
vec3 burning(vec3 hue, float heat) {
    if (Far <= 0.0) { return hue; }
    float high = max(max(hue.r, hue.g), max(hue.b, 0.001)); hue /= high;
    vec3 rim = pow(hue, vec3(1.7)) * 0.62, core = mix(hue, hue.b > hue.g ? vec3(1.0) : vec3(1.0, 0.94, 0.74), 0.75) * 1.45;
    return high * (heat < 0.42 ? mix(rim, hue * 1.05, heat / 0.42) : mix(hue * 1.05, core, pow((heat - 0.42) / 0.58, 1.6)));
}
vec2 turn(vec2 p, float angle) { float s = sin(angle), c = cos(angle); return vec2(c * p.x - s * p.y, s * p.x + c * p.y); }

void main() {
    float time = GameTime * 1200.0, power = shade.a;
    if (power < 0.004) { discard; }
    // As a shape loses strength it loses pieces first and brightness later: an even fade looks like a picture turned down.
    float lost = 1.0 - power, glow = sqrt(power);
    float light = 0.0, cover = 0.0;
    vec3 color = shade.rgb;

    if (material == BLADE) {
        // x from the tail (0) to the leading tip (1), y from the cutting edge (0) inwards (1).
        float inner = clamp(at.y, 0.0, 1.0), tail = 1.0 - clamp(at.x, 0.0, 1.0);
        float wisp = fbm(vec2(at.x * 3.6 - time * 2.4 + seed, inner * 11.0 + sin(at.x * 5.0 + seed) * 0.7)), fine = noise(vec2(at.x * 8.0 - time * 3.2, inner * 46.0 + seed));
        // Weak parts tear first: the tail, the inside, and everything as the stroke loses power.
        float gone = inner * 0.60 + tail * tail * 0.55 + (1.0 - power) * 0.55;
        float torn = smoothstep(gone - 0.14, gone + 0.20, wisp * 0.80 + fine * 0.22);
        float edge = exp(-inner * 16.0) * smoothstep(tail * 1.1 - 0.35 + (1.0 - power) * 0.6, tail * 1.1 + 0.05 + (1.0 - power) * 0.6, 0.35 + 0.65 * noise(vec2(at.x * 19.0 + seed, 3.0)));
        light = torn * (0.42 + 0.75 * smoothstep(0.5, 0.85, wisp) + 0.35 * smoothstep(0.62, 0.95, fine)) * (1.0 - inner * 0.55) + edge * 1.9;
        cover = clamp(torn * (0.70 - 0.45 * inner) + edge, 0.0, 1.0);
    } else if (material == STREAK) {
        // x along the line in blocks, y across it, -1 to 1.
        float side = abs(at.y), flow = fbm(vec2(at.x * 1.5 - time * 5.0 + seed, at.y * 1.7 + seed));
        float torn = smoothstep(side * 0.95 - 0.10 + lost * 0.62, side * 0.95 + 0.14 + lost * 0.62, flow + 0.12) * (1.0 - side * side);
        light = glow * (torn * (0.50 + 0.8 * flow) + exp(-side * side * 22.0) * smoothstep(lost * 0.75 - 0.05, lost * 0.75 + 0.20, flow + 0.1) * (0.7 + 0.8 * flow));
        cover = light * 0.80;
    } else if (material == RING) {
        // x along the arc in blocks, y across it, -1 to 1.
        float side = abs(at.y), grain = fbm(vec2(at.x * 0.8 - time * 0.45, seed + at.y * 0.35)), wisp = fbm(vec2(at.x * 2.2 + seed, at.y * 1.1 - time * 0.9));
        float core = exp(-pow((at.y + (wisp - 0.5) * 0.45) * 5.5, 2.0)) * smoothstep(0.22 + lost * 0.42, 0.62 + lost * 0.36, grain) * 1.5;
        light = glow * (core + smoothstep(0.34 + side * 0.38 + lost * 0.36, 0.66 + side * 0.24 + lost * 0.36, wisp) * (1.0 - side) * 0.8);
        cover = light * 0.80;
    } else if (material == POOL) {
        // x and y inside a unit disc: light that spirals into the middle of the floor.
        float r = length(at); vec2 around = at / max(r, 0.001);
        vec2 q = turn(at, (1.0 - r) * 2.6 + time * 0.55) * 2.5 + seed;
        float swirl = fbm(q + fbm(q * 1.3 - time * 0.2) * 1.2), lip = r - 0.80 + (fbm(turn(around, -time * 0.3) * 2.6 + seed) - 0.5) * 0.34;
        float arms = smoothstep(0.40 + lost * 0.22, 0.70 + lost * 0.22, swirl) * (1.0 - smoothstep(-0.10, 0.16, lip));
        float motes = step(0.955, hash(floor(q * 5.0))) * smoothstep(0.5, 0.0, length(fract(q * 5.0) - 0.5)) * (0.5 + 0.5 * sin(time * 5.0 + hash(floor(q * 5.0) + 3.0) * 40.0));
        light = glow * (exp(-abs(lip) * 15.0) * (0.10 + 1.5 * swirl * smoothstep(lost * 0.55, lost * 0.55 + 0.25, swirl)) + arms * (0.35 + 0.55 * r) + motes * 1.6 * (1.0 - smoothstep(0.7, 1.0, r)) + exp(-r * r * 7.0) * 0.35 * power);
        light *= 1.0 - smoothstep(0.93, 1.0, r);
        cover = light * 0.75;
    } else if (material == BEAM) {
        // x across the beam, -1 to 1, y height in blocks.
        float side = abs(at.x), sway = (fbm(vec2(at.y * 0.55 - time * 1.6, seed)) - 0.5) * 0.35, x = abs(at.x + sway * (1.0 - side));
        float rise = fbm(vec2(at.x * 4.5 + seed, at.y * 0.42 - time * 2.8)), strand = noise(vec2(at.x * 15.0 + seed, at.y * 0.22 - time * 3.6));
        float torn = smoothstep(x * 0.95 - 0.05 + lost * 0.42, x * 0.95 + 0.24 + lost * 0.42, rise + 0.10) * (1.0 - side * side);
        light = glow * (torn * (0.30 + 1.0 * smoothstep(0.40, 0.85, strand)) + exp(-x * x * 30.0) * smoothstep(lost * 0.8 - 0.1, lost * 0.8 + 0.15, rise + 0.15) * (0.6 + 0.9 * rise));
        // It comes out of the floor instead of being cut off by it.
        light *= smoothstep(-0.05, 0.10 + 0.45 * side, at.y) * soft(0.30);
        cover = light * 0.75;
    } else if (material == FLAME) {
        // x along the base in blocks, y from the root (0) to the tip (1).
        float lick = fbm(vec2(at.x * 2.3 + seed, at.y * 1.6 - time * 2.4)), tongue = noise(vec2(at.x * 5.2 + seed + (lick - 0.5) * 0.8, time * 1.3));
        float shape = 0.30 + 0.75 * tongue + (lick - 0.5) * 0.9 - at.y * 1.15 - lost * 0.55;
        float flame = smoothstep(0.0, 0.32, shape) * smoothstep(1.0, 0.75, at.y) * smoothstep(-0.02, 0.10, at.y), heart = smoothstep(0.30, 0.85, shape);
        flame *= soft(0.35);
        color = burning(color, clamp((shape * 0.95 + (0.5 - at.y) * 0.15) * (0.30 + 1.15 * lick), 0.0, 1.0));
        light = glow * flame * (0.55 + 1.2 * heart);
        cover = light * (Far > 0.0 ? 0.95 : 0.80); // Thin fire in front of a blue sky turns pink.
    } else if (material == AURA) {
        // x across, -1 to 1, y from the feet (0) to the tips (1): fire that streams up around a body standing in front of it.
        float side = abs(at.x), pull = fbm(vec2(at.x * 1.4 + seed, at.y * 1.1 - time * 1.5));
        float lick = fbm(vec2(at.x * 3.0 + (pull - 0.5) * 1.6 + seed, at.y * 3.0 - time * 3.4)), fine = noise(vec2(at.x * 9.0 + seed, at.y * 4.5 - time * 5.2));
        float wide = 0.86 * pow(max(1.0 - at.y, 0.0), 0.85) * (0.72 + 0.28 * smoothstep(0.0, 0.25, at.y));
        float shape = (wide - side) * 1.7 + (lick - 0.52) * 2.1 - lost * 0.45;
        float flame = smoothstep(0.0, 0.30, shape) * smoothstep(1.0, 0.86, side) * smoothstep(1.0, 0.90, at.y) * smoothstep(0.0, 0.10, at.y), rim = flame * (1.0 - smoothstep(0.10, 0.55, shape));
        flame *= soft(0.45); rim *= soft(0.45);
        color = burning(color, clamp((shape * 0.62 + (0.45 - at.y) * 0.20) * (0.25 + 1.25 * lick), 0.0, 1.0));
        light = glow * flame * (0.22 + 0.85 * smoothstep(0.35, 0.80, lick) * (0.55 + 0.65 * fine) + rim * 0.55);
        cover = light * (Far > 0.0 ? 0.95 : 0.70);
    } else if (material == RAYS) {
        // x and y inside a unit disc facing the camera: light escaping between solid things.
        float r = length(at); vec2 around = turn(at / max(r, 0.001), time * 0.35);
        float shaft = noise(around * 7.0 + seed) * 0.65 + noise(turn(around, -time * 0.8) * 13.0 + seed) * 0.35;
        light = power * (smoothstep(0.42 + r * 0.22, 0.86, shaft) * exp(-r * 1.9) * 1.7 + exp(-r * r * 22.0) * 1.3) * (1.0 - smoothstep(0.7, 1.0, r)) * soft(0.60);
        cover = light * 0.65;
    } else if (material == FACET) {
        // One lit face of a solid shard; x and y are two of its three corner weights, so all three edges can catch light.
        float edge = min(min(at.x, at.y), 1.0 - at.x - at.y), grain = noise(at * 7.0 + seed);
        float rim = 1.0 - smoothstep(0.0, 0.075, edge);
        light = power * (0.80 + 0.30 * grain + rim * 0.85);
        cover = power * 0.94;
        color *= 0.92 + 0.16 * grain;
    } else if (material == ORB) {
        // x and y inside a unit disc facing the camera: a boiling core with arcs that leap off it.
        float r = length(at); vec2 around = at / max(r, 0.001);
        float boil = fbm(turn(at, time * 1.4) * 3.2 + seed), reach = 0.44 + (fbm(turn(around, -time * 1.1) * 2.4 + time * 0.8 + seed) - 0.5) * 0.65;
        reach -= lost * 0.18;
        light = glow * (smoothstep(reach + 0.06, reach - 0.22, r) * (0.45 + 1.0 * boil) + exp(-r * r * 24.0) * 1.8 + smoothstep(0.55, 0.9, boil) * exp(-r * 3.5) * 0.8) * (1.0 - smoothstep(0.75, 1.0, r)) * soft(0.60);
        cover = light * 0.80;
    } else if (material == DUST) {
        // x and y inside a unit disc: a heap of round billows lit from above, eaten away from its edge as it thins.
        float r = length(at), slow = time * 0.30;
        vec2 bent = at + (vec2(fbm(at * 2.1 + seed + slow), fbm(at * 2.1 + seed + 9.1 - slow)) - 0.5) * 0.62;
        float high = 0.0; vec3 normal = vec3(0.0, 0.0, 0.001);
        for (int i = 0; i < 7; i++) {
            float n = float(i), size = 0.30 + 0.26 * hash(vec2(n + 3.0, seed));
            vec2 off = bent - (vec2(hash(vec2(n, seed)), hash(vec2(seed, n + 7.0))) - 0.5) * 1.05;
            float lump = size * size - dot(off, off);
            if (lump > 0.0) { lump = sqrt(lump); normal += vec3(off, lump) / size * lump * lump * lump; high = max(high, lump); }
        }
        float fine = fbm(bent * 4.6 + seed * 1.7 - slow * 0.6), lit = max(dot(normalize(normal), vec3(0.34, 0.80, 0.50)), 0.0);
        float eaten = (1.0 - power) * (0.10 + 0.52 * fbm(at * 2.6 + seed + 31.0)) + (fine - 0.5) * 0.16;
        float body = smoothstep(0.02, 0.36, high - eaten) * smoothstep(1.0, 0.72, r) * soft(0.75);
        light = body * (0.46 + 0.52 * lit) * (0.84 + 0.32 * fine) * (0.86 + 0.14 * smoothstep(0.0, 0.5, high));
        cover = body * (0.30 + 0.62 * power);
        fragColor = vec4(color * light * (0.30 + 0.62 * power), cover) * ColorModulator * sight();
        if (cover < 0.004) { discard; }
        return;
    } else if (material == VOID) {
        // The far side of a portal: slow clouds, stars, and a light at the end of it.
        float r = length(at), slow = time * 0.05;
        vec2 q = turn(at, slow) * 1.25 + seed, grid = turn(at, slow * 0.6) * 9.0;
        float cloud = fbm(q + fbm(q * 1.5 + slow) * 1.2), pick = hash(floor(grid) + seed);
        float star = step(0.93, pick) * exp(-dot(fract(grid) - 0.5, fract(grid) - 0.5) * 60.0) * (0.55 + 0.45 * sin(time * 2.2 + pick * 90.0));
        light = 0.035 + smoothstep(0.42, 0.86, cloud) * 0.34 + exp(-r * r * 5.0) * (0.55 + 0.5 * cloud) + star * 1.5;
        light *= power; cover = 0.97 * power;
    } else if (material == SWIRL) {
        // One sheet of the current that runs into it. The nearer the middle, the tighter it is wound.
        float r = length(at);
        vec2 q = turn(at, 1.5 / (r + 0.30) + time * 0.42) * 1.7 + seed;
        float bent = fbm(q * 1.3 + seed), flow = fbm(q * 1.6 + bent * 1.5), thread = 1.0 - abs(noise(q * 2.6 + bent * 2.2) * 2.0 - 1.0);
        float body = smoothstep(0.46, 0.80, flow) * smoothstep(0.03, 0.42, r);
        light = power * body * (0.30 + 1.15 * pow(thread, 5.0) + 0.35 * smoothstep(0.70, 0.90, flow));
        cover = light * 0.55;
    } else if (material == SPIKE) {
        // One ray of a hit, x from its root to its point, y across: solid right up to a hard edge, of which one pixel is soft.
        float half_ = at.x < 0.10 ? mix(0.42, 1.0, at.x / 0.10) : (1.0 - at.x) / 0.90;
        float solid = power * clamp((half_ - abs(at.y)) / max(fwidth(at.y), 0.0001) + 0.5, 0.0, 1.0);
        if (solid < 0.004) { discard; }
        // Its white inside is brighter than white while light is collected: the tone curve would turn plain white grey, and only what is brighter throws a halo.
        float burn = Far > 0.0 ? 1.0 + 1.6 * smoothstep(0.80, 1.0, min(color.r, min(color.g, color.b))) : 1.0;
        fragColor = vec4(color * burn * solid, solid) * ColorModulator;
        return;
    } else {
        light = power; cover = power * 0.4;
    }
    if (material == FLAME || material == ORB || material == RAYS || material == POOL) { float left = sight(); light *= left; cover *= left; }
    cover = clamp(cover, 0.0, 1.0);
    if (light + cover < 0.004) { discard; }
    fragColor = vec4(color * min(light, 1.0) + mix(color, WHITE_HOT, 0.85) * max(light - 0.8, 0.0), max(cover, 0.004)) * ColorModulator;
}
