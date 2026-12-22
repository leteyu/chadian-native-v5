package com.chadianwangle.v5.core;

import android.graphics.Color;
import com.chadianwangle.v5.model.AppModels.MeshSkin;

/**
 * Flagship Pure-White / Obsidian-Dark Design System + 6 Iridescent Pastel Mesh Skins.
 * Matches the Swiftly-inspired ultra-minimalist aesthetic with high-contrast monochrome charcoal ink
 * and optical dark floating pill dock.
 */
public final class ThemeTokens {
    private ThemeTokens() {}

    public static final MeshSkin[] MESH_SKINS = new MeshSkin[] {
        new MeshSkin(0, "星雾蓝", 0xFFEFF1F7, 0xFFDDEBF9, 0xFF88C2F8, 0x727BB9FA, 0x62E8C7E2, 0xFF1A1D24, 0xFF4E5563),
        new MeshSkin(1, "朝霞珊瑚", 0xFFFBF0F3, 0xFFF7C6D0, 0xFFF29A7E, 0x70F3987E, 0x64F8D296, 0xFF1D181A, 0xFF5D4C52),
        new MeshSkin(2, "青柠薄荷", 0xFFE5F7EC, 0xFF9FE4B8, 0xFFE7E08E, 0x6A7ADFA4, 0x68F2E482, 0xFF15201A, 0xFF435B4C),
        new MeshSkin(3, "落日琥珀", 0xFFEEF0F6, 0xFFE6EFEA, 0xFFF4B86A, 0x70F4B25E, 0x649DD9E8, 0xFF1E1B16, 0xFF5A5244),
        new MeshSkin(4, "紫罗兰雾", 0xFFF3F0FC, 0xFFD8CBFA, 0xFF9EB6F9, 0x72A699FA, 0x64F2BFE0, 0xFF1B1926, 0xFF524B68),
        new MeshSkin(5, "海盐苍蓝", 0xFFEDF6F8, 0xFFBBE5EE, 0xFF8AB5F8, 0x6E80CAF4, 0x64C7F0D6, 0xFF151E24, 0xFF465B68)
    };

    public static final class Palette {
        public final boolean dark;
        public final int bg;
        public final int surface;
        public final int surfaceElevated;
        public final int tonal;
        public final int input;
        public final int border;
        public final int borderStrong;
        public final int textPrimary;
        public final int textSecondary;
        public final int textMuted;
        public final int inkBg;
        public final int inkFg;
        public final int dockBg;
        public final int dockActive;
        public final int dockFg;
        public final int dockMuted;
        public final int accent;
        public final int accentSoft;
        public final int teal;
        public final int tealSoft;
        public final int orange;
        public final int orangeSoft;
        public final int danger;
        public final int dangerSoft;
        public final int tagHwBg;
        public final int tagHwFg;
        public final int tagExamBg;
        public final int tagExamFg;
        public final int tagChapBg;
        public final int tagChapFg;
        public final int scrim;

        private Palette(boolean dark) {
            this.dark = dark;
            if (!dark) {
                bg = 0xFFFFFFFF;
                surface = 0xFFFFFFFF;
                surfaceElevated = 0xFFFFFFFF;
                tonal = 0xFFF3F4F7;
                input = 0xFFF3F4F7;
                border = 0x14000000;
                borderStrong = 0x26000000;
                textPrimary = 0xFF16181D;
                textSecondary = 0xFF525866;
                textMuted = 0xFF8B92A0;
                inkBg = 0xFF16181D;
                inkFg = 0xFFFFFFFF;
                dockBg = 0xFF16181D;
                dockActive = 0xFF2B2E36;
                dockFg = 0xFFFFFFFF;
                dockMuted = 0xFF8C92A0;
                accent = 0xFF2563EB;
                accentSoft = 0xFFEBF2FF;
                teal = 0xFF15803D;
                tealSoft = 0xFFE6F6EC;
                orange = 0xFFC2640C;
                orangeSoft = 0xFFFEF0DC;
                danger = 0xFFDC2626;
                dangerSoft = 0xFFFEE8E7;
                tagHwBg = 0xFFEDF4FF;
                tagHwFg = 0xFF2563EB;
                tagExamBg = 0xFFF3EEFF;
                tagExamFg = 0xFF6D28D9;
                tagChapBg = 0xFFE7F7ED;
                tagChapFg = 0xFF15803D;
                scrim = 0x66000000;
            } else {
                bg = 0xFF0D0E12;
                surface = 0xFF16181F;
                surfaceElevated = 0xFF1D2029;
                tonal = 0xFF232733;
                input = 0xFF232733;
                border = 0x1AFFFFFF;
                borderStrong = 0x2EFFFFFF;
                textPrimary = 0xFFF5F7FA;
                textSecondary = 0xFFAAB1BF;
                textMuted = 0xFF747B8A;
                inkBg = 0xFFF5F7FA;
                inkFg = 0xFF0D0E12;
                dockBg = 0xFF1D2029;
                dockActive = 0xFF323746;
                dockFg = 0xFFF5F7FA;
                dockMuted = 0xFF878F9E;
                accent = 0xFF60A5FA;
                accentSoft = 0xFF1B2B45;
                teal = 0xFF4ADE80;
                tealSoft = 0xFF153624;
                orange = 0xFFFB923C;
                orangeSoft = 0xFF3D2512;
                danger = 0xFFF87171;
                dangerSoft = 0xFF3F1A1A;
                tagHwBg = 0xFF1A2842;
                tagHwFg = 0xFF7BB3FF;
                tagExamBg = 0xFF291F42;
                tagExamFg = 0xFFC4B5FD;
                tagChapBg = 0xFF143322;
                tagChapFg = 0xFF6EE7B7;
                scrim = 0x99000000;
            }
        }
    }

    public static final Palette LIGHT = new Palette(false);
    public static final Palette DARK = new Palette(true);

    public static Palette of(boolean dark) {
        return dark ? DARK : LIGHT;
    }

    public static int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }
}
