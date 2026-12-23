#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec4 shade;
out vec2 at;
flat out int material;
flat out float seed;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    shade = Color;
    at = UV0;
    material = UV2.x;
    seed = float(UV2.y) * 0.731;
}
