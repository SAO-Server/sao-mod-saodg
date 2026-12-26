#version 150

// Joins the fight's light with the finished picture. Everything that glows is first drawn into a buffer that can hold more
// than full brightness. Passes 0 and 1 shrink its bright parts step by step, pass 2 widens them again into a soft halo, and
// pass 3 lights the floor and mobs around each source, bends the air, and lays light and halo over the world.

uniform sampler2D Source;
uniform sampler2D Base;
uniform sampler2D Scene;   // the world without effects
uniform sampler2D Depth;   // and its depth
uniform int Pass;
uniform vec2 Texel;
uniform float Aspect;
uniform float Bloom;
uniform int WarpCount;
uniform int LightCount;
uniform mat4 Warps;        // one ring per column: middle on the screen, radius in screen heights, strength
uniform mat4 PlacesA;      // one light per column: place in view space, reach in blocks
uniform mat4 PlacesB;
uniform mat4 ColorsA;      // its colour and strength
uniform mat4 ColorsB;
uniform mat4 Unproject;

in vec2 screen;

out vec4 fragColor;

float peak(vec3 c) { return max(c.r, max(c.g, c.b)); }
float luma(vec3 c) { return dot(c, vec3(0.30, 0.59, 0.11)); }

/** Only light glows. Dust in the sun can be just as bright, but it never gives off more than it covers. */
vec3 emitted(vec2 at) {
    vec4 c = texture(Source, at);
    float high = peak(c.rgb);
    vec3 light = c.rgb * smoothstep(0.98, 1.18, high / max(c.a, 0.02)) * smoothstep(0.10, 0.70, high);
    // The halo is more saturated than its source, so a white-hot core sits in a ring of its own colour.
    light = max(vec3(0.0), mix(vec3(luma(light)), light, 1.4));
    return light / (1.0 + 0.22 * high);
}
vec3 tap(vec2 at) { return Pass == 0 ? emitted(at) : texture(Source, at).rgb; }

/**
 * Overlapping light runs far past 1. Two ways to bring it back: scaling keeps the colour but turns hot parts into one flat
 * tone, squeezing each channel by itself lets orange run through yellow to white. Mixed, there is a hot core and still a colour.
 */
vec3 tone(vec3 c) {
    const float knee = 0.70, room = 1.0 - knee;
    float high = peak(c);
    if (high <= knee) { return c; }
    vec3 kept = c * (knee + room * (1.0 - exp(-(high - knee) / room * 0.60))) / high;
    vec3 burnt = min(c, vec3(knee)) + room * (1.0 - exp(-max(c - knee, vec3(0.0)) / room * 0.60));
    return mix(kept, burnt, 0.66 * smoothstep(1.0, 2.8, high));
}

vec3 place(ivec2 pixel, ivec2 size) {
    pixel = clamp(pixel, ivec2(0), size - 1);
    vec4 view = Unproject * vec4(vec3((vec2(pixel) + 0.5) / vec2(size), texelFetch(Depth, pixel, 0).r) * 2.0 - 1.0, 1.0);
    return view.xyz / view.w;
}
/** Slope towards the nearer of two neighbours: the other one may already lie on a different object. */
vec3 slope(vec3 at, vec3 before, vec3 after) { return abs(before.z - at.z) < abs(after.z - at.z) ? at - before : after - at; }

vec3 shine(vec3 at, vec3 normal, vec4 from, vec4 tint) {
    vec3 way = from.xyz - at;
    float far = length(way), share = far / max(from.w, 0.01), fall = max(0.0, 1.0 - share * share);
    return tint.rgb * tint.w * fall * fall / (1.0 + 1.6 * share * share) * (0.34 + 0.66 * max(0.0, dot(normal, way / max(far, 0.001))));
}

void main() {
    if (Pass < 2) {
        vec3 sum = tap(screen) * 4.0 + tap(screen + Texel) + tap(screen - Texel) + tap(screen + vec2(Texel.x, -Texel.y)) + tap(screen + vec2(-Texel.x, Texel.y));
        fragColor = vec4(sum / 8.0, 1.0);
        return;
    }
    if (Pass == 2) {
        vec2 far = Texel * 2.0;
        vec3 sum = texture(Source, screen + vec2(far.x, 0.0)).rgb + texture(Source, screen - vec2(far.x, 0.0)).rgb + texture(Source, screen + vec2(0.0, far.y)).rgb + texture(Source, screen - vec2(0.0, far.y)).rgb;
        sum += 2.0 * (texture(Source, screen + Texel).rgb + texture(Source, screen - Texel).rgb + texture(Source, screen + vec2(Texel.x, -Texel.y)).rgb + texture(Source, screen + vec2(-Texel.x, Texel.y)).rgb);
        fragColor = vec4(texture(Base, screen).rgb + sum / 12.0 * 0.85, 1.0);
        return;
    }

    vec2 push = vec2(0.0);
    for (int i = 0; i < WarpCount; i++) {
        vec4 ring = Warps[i];
        vec2 way = (screen - ring.xy) * vec2(Aspect, 1.0);
        float far = length(way), off = (far - ring.z) / (ring.z * 0.28 + 0.015);
        push += way / max(far, 0.0001) * exp(-off * off) * ring.w / vec2(Aspect, 1.0);
    }
    vec2 at = clamp(screen - push, vec2(0.001), vec2(0.999));
    vec3 world = texture(Scene, at).rgb;
    if (WarpCount > 0) {
        world.r = texture(Scene, clamp(screen - push * 1.2, vec2(0.001), vec2(0.999))).r;
        world.b = texture(Scene, clamp(screen - push * 0.8, vec2(0.001), vec2(0.999))).b;
    }
    if (LightCount > 0) {
        ivec2 size = textureSize(Depth, 0), pixel = ivec2(at * vec2(size));
        if (texelFetch(Depth, clamp(pixel, ivec2(0), size - 1), 0).r < 0.99999) {
            vec3 here = place(pixel, size);
            vec3 normal = cross(slope(here, place(pixel - ivec2(1, 0), size), place(pixel + ivec2(1, 0), size)), slope(here, place(pixel - ivec2(0, 1), size), place(pixel + ivec2(0, 1), size)));
            if (dot(normal, normal) > 0.0) {
                normal = normalize(normal);
                if (dot(normal, here) > 0.0) { normal = -normal; }
                vec3 sum = vec3(0.0);
                for (int i = 0; i < LightCount; i++) { sum += i < 4 ? shine(here, normal, PlacesA[i], ColorsA[i]) : shine(here, normal, PlacesB[i - 4], ColorsB[i - 4]); }
                // At night the picture is almost black, so some of the material's own colour is added back or there would be
                // nothing for the light to show. A sunlit white floor has no room to get brighter: there everything the light
                // lacks steps back instead, the way an eye adapts, so fire turns snow orange and seams stay visible.
                sum *= mix(1.70, 0.45, smoothstep(0.05, 0.90, luma(world)));
                // Close to a strong source the floor would become one flat colour and look like a danger zone.
                sum /= 1.0 + 0.60 * peak(sum);
                world += sum * (world * 1.5 + world / (luma(world) + 0.16) * 0.70);
                world = mix(min(world, 1.0), world / max(1.0, peak(world)), 0.85);
            }
        }
    }
    vec4 glow = max(texture(Source, at), vec4(0.0));
    vec3 color = world * (1.0 - min(glow.a, 1.0)) + tone(glow.rgb);
    vec3 halo = 1.0 - exp(-texture(Base, at).rgb * Bloom);
    color += halo * max(vec3(0.0), 1.0 - color * 0.82);
    // Dark gradients have only a few steps of brightness; noise too weak to see keeps them from turning into bands.
    float grain = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
    fragColor = vec4(color + grain / 255.0, 1.0);
}
