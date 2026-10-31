package cn.saodg.client.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 完成 is a confirm: the blue O of 选择 / 开启. The red X stays on real close and cancel actions. */
class DoneButtonTest {
    private static List<Integer> colours(SaoPalette p, SaoPainter.Role role) {
        var out = new ArrayList<Integer>();
        SaoPainter.button(new SaoSurface() {
            @Override public void fill(float x0, float y0, float x1, float y1, int argb) {}
            @Override public void poly(int argb, float... xy) { out.add(argb); }
            @Override public void text(String text, float x, float y, int argb) {}
            @Override public int textWidth(String text) { return text.length() * 9; }
        }, p, 500, 300, 74, 20, "完成", role, true, false, false, false);
        return out;
    }

    @Test void doneWearsTheBlueConfirmIconInBothThemes() {
        for (SaoPalette p : new SaoPalette[] {SaoPalette.LIGHT, SaoPalette.DARK}) {
            List<Integer> done = colours(p, SaoPainter.Role.DONE), primary = colours(p, SaoPainter.Role.PRIMARY), close = colours(p, SaoPainter.Role.CLOSE);
            assertEquals(primary, done, "完成 draws exactly the 选择 / 开启 icon");
            assertTrue(done.contains(p.ok()) && !done.contains(p.no()), "blue, not red");
            assertTrue(close.contains(p.no()), "关闭 / 取消 keep the red X");
        }
    }

    @Test void doneIsNeverLitAsAChoice() {
        var lit = new ArrayList<Integer>();
        SaoPainter.button(new SaoSurface() {
            @Override public void fill(float x0, float y0, float x1, float y1, int argb) { lit.add(argb); }
            @Override public void poly(int argb, float... xy) {}
            @Override public void text(String text, float x, float y, int argb) {}
            @Override public int textWidth(String text) { return text.length() * 9; }
        }, SaoPalette.DARK, 0, 0, 74, 20, "完成", SaoPainter.Role.DONE, true, false, false, true);
        assertNotEquals(SaoPalette.DARK.amber(), lit.get(0), "a selected flag never turns 完成 amber");
    }
}
