import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;

/**
 * Preview-only render of Angry's reward chest block models (assets/saodg/models/block/reward_chest*.json) with the vanilla
 * block textures they name, at the vanilla GUI block display (30° / 225° / 0.625). Element rotations (the open lid) are
 * applied. Lighting is the flat per-face block shade, an approximation of the game's GUI item light.
 */
final class Chest3D {
    private static final Map<String, List<Face>> MODELS = new HashMap<>();
    private static final Map<String, BufferedImage> TEXTURES = new HashMap<>();
    static Path repo = Path.of("."), textures = Path.of(System.getProperty("tex", "."));
    record Face(double[][] corners, String texture, double shade, double[] uv) {}

    static void draw(Graphics2D g, String tier, boolean open, double cx, double cy, double size, double yaw) {
        String name = "reward_chest" + (tier.equals("common") || tier.isEmpty() ? "" : "_" + tier) + (open ? "_open" : "");
        List<Face> faces = MODELS.computeIfAbsent(name, Chest3D::load);
        double ry = Math.toRadians(225 + yaw), rx = Math.toRadians(30), k = .625 * size;
        record Drawn(double z, double[][] pts, Face face) {}
        List<Drawn> list = new ArrayList<>();
        for (Face f : faces) {
            double[][] pts = new double[4][]; double z = 0;
            for (int i = 0; i < 4; i++) {
                double x = f.corners[i][0] / 16 - .5, y = f.corners[i][1] / 16 - .5, zz = f.corners[i][2] / 16 - .5;
                double x1 = x * Math.cos(ry) + zz * Math.sin(ry), z1 = -x * Math.sin(ry) + zz * Math.cos(ry);
                double y2 = y * Math.cos(rx) - z1 * Math.sin(rx), z2 = y * Math.sin(rx) + z1 * Math.cos(rx);
                pts[i] = new double[] {cx + x1 * k, cy - y2 * k}; z += z2;
            }
            list.add(new Drawn(z / 4, pts, f));
        }
        list.sort(Comparator.comparingDouble(Drawn::z));
        var hints = g.getRenderingHints();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        for (Drawn d : list) {
            // the quad's corner order is TL, TR, BR, BL; skip faces seen edge-on or from behind
            double ax = d.pts[1][0] - d.pts[0][0], ay = d.pts[1][1] - d.pts[0][1], bx = d.pts[3][0] - d.pts[0][0], by = d.pts[3][1] - d.pts[0][1];
            if (ax * by - ay * bx <= 1e-6) { continue; }
            BufferedImage tex = texture(d.face.texture); if (tex == null) { continue; }
            double scale = tex.getWidth() / 16.0;
            double[] uv = d.face.uv; int u0 = (int) Math.floor(Math.min(uv[0], uv[2]) * scale), v0 = (int) Math.floor(Math.min(uv[1], uv[3]) * scale);
            int uw = Math.max(1, (int) Math.ceil(Math.abs(uv[2] - uv[0]) * scale)), vh = Math.max(1, (int) Math.ceil(Math.abs(uv[3] - uv[1]) * scale));
            int max = tex.getWidth() - 1;
            u0 = Math.max(0, Math.min(u0, max)); v0 = Math.max(0, Math.min(v0, max));
            BufferedImage sub = tex.getSubimage(u0, v0, Math.min(uw, tex.getWidth() - u0), Math.min(vh, tex.getHeight() - v0));
            Path2D clip = new Path2D.Double(); clip.moveTo(d.pts[0][0], d.pts[0][1]); for (int i = 1; i < 4; i++) { clip.lineTo(d.pts[i][0], d.pts[i][1]); } clip.closePath();
            var old = g.getTransform(); var oldClip = g.getClip();
            AffineTransform at = new AffineTransform(ax / sub.getWidth(), ay / sub.getWidth(), bx / sub.getHeight(), by / sub.getHeight(), d.pts[0][0], d.pts[0][1]);
            g.clip(clip); g.drawImage(sub, at, null);
            g.setClip(oldClip);
            g.setColor(new Color(0, 0, 0, (int) Math.round(255 * (1 - d.face.shade)))); g.fill(clip);
            g.setStroke(new BasicStroke(.35F)); g.setColor(new Color(0, 0, 0, 40)); g.draw(clip);
            g.setTransform(old);
        }
        g.setRenderingHints(hints);
    }

    static BufferedImage texture(String ref) {
        return TEXTURES.computeIfAbsent(ref, r -> {
            try {
                BufferedImage img;
                if (r.startsWith("saodg:")) {
                    String path = r.substring("saodg:".length());
                    img = ImageIO.read(repo.resolve("src/main/resources/assets/saodg/textures/" + path + ".png").toFile());
                } else {
                    String path = r.replace("minecraft:", "");
                    img = ImageIO.read(textures.resolve("assets/minecraft/textures/" + path + ".png").toFile());
                }
                int w = img.getWidth();
                return img.getSubimage(0, 0, w, Math.min(w, img.getHeight())); // animated strips: first frame
            } catch (Exception e) { return null; }
        });
    }

    static List<Face> load(String name) {
        try {
            Object root = new Json(Files.readString(repo.resolve("src/main/resources/assets/saodg/models/block/" + name + ".json"))).value();
            Map<?, ?> m = (Map<?, ?>) root; Map<?, ?> tex = (Map<?, ?>) m.get("textures");
            List<Face> out = new ArrayList<>();
            for (Object o : (List<?>) m.get("elements")) {
                Map<?, ?> e = (Map<?, ?>) o; double[] a = vec(e.get("from")), b = vec(e.get("to"));
                Map<?, ?> rot = (Map<?, ?>) e.get("rotation");
                for (var entry : ((Map<?, ?>) e.get("faces")).entrySet()) {
                    String dir = (String) entry.getKey(); Map<?, ?> face = (Map<?, ?>) entry.getValue();
                    String t = (String) face.get("texture"); if (t.startsWith("#")) { t = (String) tex.get(t.substring(1)); }
                    double[][] c; double[] uv; double shade;
                    switch (dir) {
                        case "north" -> { c = new double[][] {{b[0], b[1], a[2]}, {a[0], b[1], a[2]}, {a[0], a[1], a[2]}, {b[0], a[1], a[2]}}; uv = new double[] {16 - b[0], 16 - b[1], 16 - a[0], 16 - a[1]}; shade = .8; }
                        case "south" -> { c = new double[][] {{a[0], b[1], b[2]}, {b[0], b[1], b[2]}, {b[0], a[1], b[2]}, {a[0], a[1], b[2]}}; uv = new double[] {a[0], 16 - b[1], b[0], 16 - a[1]}; shade = .8; }
                        case "east" -> { c = new double[][] {{b[0], b[1], b[2]}, {b[0], b[1], a[2]}, {b[0], a[1], a[2]}, {b[0], a[1], b[2]}}; uv = new double[] {16 - b[2], 16 - b[1], 16 - a[2], 16 - a[1]}; shade = .6; }
                        case "west" -> { c = new double[][] {{a[0], b[1], a[2]}, {a[0], b[1], b[2]}, {a[0], a[1], b[2]}, {a[0], a[1], a[2]}}; uv = new double[] {a[2], 16 - b[1], b[2], 16 - a[1]}; shade = .6; }
                        case "up" -> { c = new double[][] {{a[0], b[1], a[2]}, {b[0], b[1], a[2]}, {b[0], b[1], b[2]}, {a[0], b[1], b[2]}}; uv = new double[] {a[0], a[2], b[0], b[2]}; shade = 1; }
                        default -> { c = new double[][] {{a[0], a[1], b[2]}, {b[0], a[1], b[2]}, {b[0], a[1], a[2]}, {a[0], a[1], a[2]}}; uv = new double[] {a[0], 16 - b[2], b[0], 16 - a[2]}; shade = .5; }
                    }
                    if (face.get("uv") != null) { uv = vec(face.get("uv")); }
                    if (rot != null) { double[] origin = vec(rot.get("origin")); double ang = Math.toRadians(((Number) rot.get("angle")).doubleValue()); String axis = (String) rot.get("axis");
                        for (double[] p : c) { rotate(p, origin, axis, ang); } }
                    out.add(new Face(c, t, shade, uv));
                }
            }
            return out;
        } catch (Exception e) { throw new RuntimeException(name, e); }
    }
    static void rotate(double[] p, double[] o, String axis, double a) {
        double x = p[0] - o[0], y = p[1] - o[1], z = p[2] - o[2], c = Math.cos(a), s = Math.sin(a);
        switch (axis) {
            case "x" -> { p[1] = o[1] + y * c - z * s; p[2] = o[2] + y * s + z * c; }
            case "y" -> { p[0] = o[0] + x * c + z * s; p[2] = o[2] - x * s + z * c; }
            default -> { p[0] = o[0] + x * c - y * s; p[1] = o[1] + x * s + y * c; }
        }
    }
    static double[] vec(Object o) { List<?> l = (List<?>) o; double[] v = new double[l.size()]; for (int i = 0; i < v.length; i++) { v[i] = ((Number) l.get(i)).doubleValue(); } return v; }

    /** Minimal JSON reader for model files. */
    static final class Json {
        final String s; int i;
        Json(String s) { this.s = s; }
        Object value() {
            ws(); char c = s.charAt(i);
            if (c == '{') { i++; Map<String, Object> m = new LinkedHashMap<>(); ws(); if (s.charAt(i) == '}') { i++; return m; }
                while (true) { ws(); String k = (String) value(); ws(); i++; m.put(k, value()); ws(); if (s.charAt(i++) == '}') { return m; } } }
            if (c == '[') { i++; List<Object> l = new ArrayList<>(); ws(); if (s.charAt(i) == ']') { i++; return l; }
                while (true) { l.add(value()); ws(); if (s.charAt(i++) == ']') { return l; } } }
            if (c == '"') { int j = s.indexOf('"', i + 1); String v = s.substring(i + 1, j); i = j + 1; return v; }
            if (s.startsWith("true", i)) { i += 4; return true; } if (s.startsWith("false", i)) { i += 5; return false; } if (s.startsWith("null", i)) { i += 4; return null; }
            int j = i; while (j < s.length() && "+-0123456789.eE".indexOf(s.charAt(j)) >= 0) { j++; } double d = Double.parseDouble(s.substring(i, j)); i = j; return d;
        }
        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) { i++; } }
    }
}
