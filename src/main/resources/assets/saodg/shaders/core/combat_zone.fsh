#version 150

// Ground decal for combat cues. "local" is the attack frame in blocks: x to the right of the facing, y forward.
// zoneDistance must stay identical to AttackZone#distance: the drawn edge is the edge the server tests.
// Output is premultiplied, so one pass can both tint dark floors and glow over bright ones.
// ZonePainter draws the same cues from vanilla geometry for shader packs; keep the two in step.

uniform vec4 ColorModulator;
uniform vec4 Zone;    // shape (0 circle, 1 cone, 2 lane), extent, width, mode
uniform vec4 Timing;  // progress 0..1, opacity, seconds, pattern (1 cells: can be interrupted, 0 bands: cannot, 2 thin rings: a boss is gone)
uniform float Age;    // ticks since this mode began
uniform vec4 Tint;
uniform vec4 Hot;     // rgb, flash strength

in vec2 local;
in vec4 shade;

out vec4 fragColor;

const int WINDUP = 0, IMPACT = 1, DASH = 2, BREAK = 3, ARRIVAL = 4, SHOCKWAVE = 5, SHELL = 6;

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

// xy: cell id, z: distance to the nearest cell wall, for cells one unit wide.
vec3 cells(vec2 p) {
    const vec2 size = vec2(1.0, 1.7320508);
    vec4 center = floor(vec4(p, p - vec2(0.5, 0.8660254)) / size.xyxy) + 0.5;
    vec4 offset = vec4(p - center.xy * size, p - vec2(0.5, 0.8660254) - center.zw * size);
    bool first = dot(offset.xy, offset.xy) < dot(offset.zw, offset.zw);
    vec2 q = abs(first ? offset.xy : offset.zw);
    return vec3(first ? center.xy : center.zw + 100.0, 0.5 - max(dot(q, size * 0.5), q.x));
}

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float line(float offset, float width, float aa) { return 1.0 - smoothstep(width, width + aa, abs(offset)); }

void main() {
    int mode = int(Zone.w + 0.5);
    float progress = Timing.x, seconds = Timing.z, flash = Hot.a;
    float d = zoneDistance(local);
    // Never thinner than a pixel, never so blurred at grazing angles that the edge disappears.
    float aa = clamp(fwidth(d) * 1.2, 0.004, 0.18);
    float inside = 1.0 - smoothstep(-aa, aa, d);
    float radius = length(local);
    float swept = Zone.x > 1.5 ? local.y / Zone.y : radius / Zone.y;

    vec3 hex = cells(local / 0.62);
    float hexLine = line(hex.z, 0.018, clamp(fwidth(local.x) + fwidth(local.y), 0.02, 0.35)) * (1.0 - smoothstep(0.12, 0.45, fwidth(local.y) + fwidth(local.x)));

    vec3 color = Tint.rgb;
    float body = 0.0;   // covers the floor
    float light = 0.0;  // adds to it
    float ink = 0.0;    // darkens it: light alone disappears on sand, snow and quartz

    float outline = (1.0 - inside) * (1.0 - smoothstep(0.09, 0.13 + aa, d)) * 0.72 + (1.0 - inside) * exp(-max(d, 0.0) * 6.0) * 0.30;

    if (mode == WINDUP) {
        // Brightens steadily to the hit. A pulse would flicker, and says nothing the sweep does not.
        float rise = progress * progress;
        color = mix(Tint.rgb, Hot.rgb, rise);
        float filled = 1.0 - smoothstep(progress - 0.01, progress + 0.01, swept);
        float front = exp(-abs(swept - progress) * Zone.y * 5.5) * step(0.001, progress);
        float bands;
        if (Timing.w > 0.5) { bands = hexLine * 1.1; }
        else if (Zone.x > 1.5) { bands = smoothstep(0.35, 0.0, abs(fract((local.y + abs(local.x) * 0.8) * 1.1 - seconds * 1.6) - 0.5)) * 0.32; }
        else { bands = smoothstep(0.30, 0.0, abs(fract(radius * 1.1 - seconds * 1.2) - 0.5)) * 0.22; }
        body = inside * (0.17 + 0.22 * filled + 0.16 * rise);
        light = inside * (bands * (0.26 + 0.5 * filled) + 0.55 * front + exp(d * 3.2) * (0.32 + 0.12 * rise) + 0.12 * rise)
                + line(d + 0.05, 0.035, aa) * 0.95
                + (1.0 - inside) * exp(-max(d, 0.0) * 6.0) * (0.22 + 0.2 * rise);
        color = mix(color, vec3(1.0, 0.93, 0.80), clamp(front * 0.55 * inside + line(d + 0.05, 0.022, aa) * (0.35 + 0.25 * rise), 0.0, 0.8));
        ink = outline;
    } else if (mode == IMPACT) {
        float fade = 1.0 - progress, burst = fade * fade * fade;
        // The filled zone is the warning; once the blow is dealt it has to be gone, or it hides what happens next.
        float fill = 1.0 - smoothstep(1.0, 4.0, Age);
        float travel = 1.0 - fade * fade;
        // Small attacks push out a small wave, so neighbouring hits do not blur into one.
        float ring = exp(-abs(d - travel * min(1.35, Zone.y * 0.25)) * mix(7.0, 3.5, progress)) * fade;
        // Brightest where the blow lands and along the rim; a uniform white disc would hide the fight.
        float core = exp(-swept * 2.6);
        color = mix(Hot.rgb, vec3(1.0, 0.93, 0.80), clamp(burst * (0.25 + 0.55 * core) + ring * 0.25, 0.0, 0.85));
        body = inside * fill * 0.45;
        light = inside * fill * flash * (0.25 + 0.65 * core) + ring * 0.95 + inside * hexLine * fade * 0.5 * step(0.5, Timing.w) + line(d + 0.05, 0.05, aa) * fade;
        ink = outline * fade * 0.8;
    } else if (mode == DASH) {
        float gap = progress - swept;
        float trail = gap >= 0.0 ? exp(-gap * 4.5) : 0.0;
        float front = exp(-abs(gap) * Zone.y * 2.4);
        float streaks = smoothstep(0.75, 1.0, hash(vec2(floor(local.x * 9.0), 3.0))) * trail;
        color = mix(Hot.rgb, vec3(1.0, 0.93, 0.82), clamp(front * 0.7, 0.0, 1.0));
        body = inside * (0.10 + 0.40 * trail);
        light = inside * (0.35 * trail + front * 0.9 + streaks * 0.55) + line(d + 0.05, 0.035, aa) * (0.35 + 0.6 * trail);
        ink = outline;
    } else if (mode == BREAK) {
        // The zone comes apart cell by cell from wherever the noise is lowest.
        float left = hash(hex.xy) * 0.75 + 0.25 - progress * 1.05;
        float alive = smoothstep(0.0, 0.04, left), dying = alive * (1.0 - smoothstep(0.0, 0.22, left));
        color = mix(Hot.rgb, Tint.rgb, smoothstep(0.0, 0.22, progress));
        body = inside * alive * 0.30;
        light = inside * (alive * (hexLine * 1.1 + 0.12) + dying * 0.75) + line(d + 0.05, 0.035, aa) * (1.0 - progress);
        ink = outline * (1.0 - progress) * 0.7;
    } else if (mode == ARRIVAL) {
        float open = 1.0 - pow(1.0 - min(progress * 2.4, 1.0), 3.0), fade = 1.0 - smoothstep(0.45, 1.0, progress);
        float r = radius / Zone.y, angle = atan(local.x, local.y) / 6.2831853;
        float w = clamp(fwidth(r) * 1.2, 0.004, 0.2);
        float outer = line(r - 0.92 * open, 0.030, w), inner = line(r - 0.66 * open, 0.016, w);
        float ticks = line(r - 0.79 * open, 0.065, w) * step(0.62, fract(angle * 12.0 + seconds * 0.35));
        float dashes = line(r - 0.50 * open, 0.030, w) * step(0.5, fract(angle * 6.0 - seconds * 0.5));
        float disc = 1.0 - smoothstep(0.88 * open, 0.95 * open + 0.001, r);
        body = disc * fade * 0.26;
        light = fade * (outer * 0.95 + inner * 0.6 + ticks * 0.75 + dashes * 0.6 + disc * exp(-r * 3.0) * 0.55 + exp(-abs(r - 0.92 * open) * 9.0) * 0.28);
        ink = fade * smoothstep(0.94 * open, 0.96 * open + 0.001, r) * (1.0 - smoothstep(0.98 * open, 1.12 * open + 0.001, r)) * 0.5;
    } else if (mode == SHOCKWAVE) {
        float fade = 1.0 - progress, front = Zone.y * (1.0 - fade * fade * fade);
        float behind = front - radius;
        float wave = behind >= 0.0 ? exp(-behind * mix(1.6, 0.7, progress)) : exp(behind * 9.0);
        color = mix(Tint.rgb, vec3(1.0, 0.97, 0.92), clamp(exp(-abs(behind) * 5.0) * 0.7, 0.0, 1.0));
        if (Timing.w > 1.5) {
            // The end of a boss: two thin rings with clear floor between them, so it can never be read as one more slam.
            float second = exp(-abs(front * 0.72 - radius) * 9.0);
            body = 0.0;
            light = (exp(-abs(behind) * 6.0) + second * 0.6) * fade + step(0.0, behind) * exp(-behind * 2.4) * fade * 0.3;
        } else {
            body = wave * fade * 0.34;
            light = wave * fade * (0.55 + hexLine * 0.9) + exp(-abs(behind) * 7.0) * fade * 0.9;
        }
        ink = smoothstep(0.02, 0.12, -behind) * exp(min(behind, 0.0) * 5.0) * fade * 0.4;
        light *= 1.0 - smoothstep(Zone.y - 0.2, Zone.y, radius);
    } else {
        // Shell around a boss: rim light comes from the vertex colour, cells drift slowly over it.
        vec3 shell = cells(local);
        float wall = line(shell.z, 0.03, clamp(fwidth(local.y) * 1.5, 0.02, 0.3));
        float sparkle = smoothstep(0.90, 1.0, sin(seconds * 1.7 + hash(shell.xy) * 6.28));
        color = mix(Tint.rgb, vec3(1.0), wall * 0.25 + sparkle * 0.2);
        body = shade.a * 0.28;
        light = shade.a * (0.45 + wall * 0.85) + (wall * 0.22 + sparkle * 0.28) * shade.g;
    }

    float opacity = Timing.y * ColorModulator.a * (mode == SHELL ? 1.0 : shade.a);
    body = clamp(body, 0.0, 1.0) * opacity;
    light = max(light, 0.0) * opacity;
    ink = clamp(ink, 0.0, 1.0) * opacity;
    if (body + light + ink < 0.004) { discard; }
    // Mostly opaque light: purely additive colour turns white over a bright floor. The shell stays airy.
    float cover = clamp(body + light * (mode == SHELL ? 0.60 : 0.85), 0.0, 1.0);
    fragColor = vec4(color * ColorModulator.rgb * (body + light), cover + ink * (1.0 - cover));
}
