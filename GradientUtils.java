package net.custom.itemeditor.util;

import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import net.minecraft.util.Formatting;

import java.util.Random;

public class GradientUtils {

    public enum Format {
        SPIGOT_AMPERSAND("Spigot (&#)"),
        MINECRAFT_AMPERSAND("Minecraft (&x)"),
        VANILLA_SECTION("Vanilla (§x)");

        private final String displayName;

        Format(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public static String stripColorCodes(String input) {
        if (input == null || input.isEmpty()) return "";
        input = input.replaceAll("(?i)[&§]#[0-9a-f]{6}", "");
        input = input.replaceAll("(?i)[&§]x([&§][0-9a-f]){6}", "");
        input = input.replaceAll("(?i)[&§][0-9a-fk-or]", "");
        return input;
    }

    public static int parseHex(String hex, int fallback) {
        if (hex == null) return fallback;
        hex = hex.trim().replace("#", "").replace("&", "");
        if (hex.length() != 6) return fallback;
        try {
            return Integer.parseInt(hex, 16) & 0xFFFFFF;
        } catch (Exception e) {
            return fallback;
        }
    }

    public static int interpolateColor(int start, int end, float factor) {
        factor = Math.max(0.0f, Math.min(1.0f, factor));
        int r1 = (start >> 16) & 0xFF, g1 = (start >> 8) & 0xFF, b1 = start & 0xFF;
        int r2 = (end >> 16) & 0xFF, g2 = (end >> 8) & 0xFF, b2 = end & 0xFF;
        int r = Math.round(r1 + (r2 - r1) * factor);
        int g = Math.round(g1 + (g2 - g1) * factor);
        int b = Math.round(b1 + (b2 - b1) * factor);
        return (r << 16) | (g << 8) | b;
    }

    public static int hsbToRgb(float hue) {
        hue = hue - (float) Math.floor(hue);
        float h = hue * 6.0f;
        int i = (int) Math.floor(h);
        float f = h - i;
        float q = 1.0f - f;
        float r, g, b;
        switch (i % 6) {
            case 0 -> { r = 1f; g = f; b = 0f; }
            case 1 -> { r = q; g = 1f; b = 0f; }
            case 2 -> { r = 0f; g = 1f; b = f; }
            case 3 -> { r = 0f; g = q; b = 1f; }
            case 4 -> { r = f; g = 0f; b = 1f; }
            default -> { r = 1f; g = 0f; b = q; }
        }
        int ri = Math.round(r * 255f);
        int gi = Math.round(g * 255f);
        int bi = Math.round(b * 255f);
        return (ri << 16) | (gi << 8) | bi;
    }

    public static String applyGradient(String text, int startColor, int endColor, Format format,
                                       boolean bold, boolean italic, boolean underline, boolean strikethrough) {
        if (text == null || text.isEmpty()) return "";
        String clean = stripColorCodes(text);
        StringBuilder sb = new StringBuilder();
        appendStylePrefix(sb, format, bold, italic, underline, strikethrough);

        int len = clean.length();
        for (int i = 0; i < len; i++) {
            char ch = clean.charAt(i);
            float factor = (len > 1) ? (float) i / (float) (len - 1) : 0.0f;
            int col = interpolateColor(startColor, endColor, factor);
            sb.append(formatColor(col, format));
            sb.append(ch);
        }
        return sb.toString();
    }

    public static String applyRainbowGradient(String text, Format format,
                                              boolean bold, boolean italic, boolean underline, boolean strikethrough) {
        if (text == null || text.isEmpty()) return "";
        String clean = stripColorCodes(text);
        StringBuilder sb = new StringBuilder();
        appendStylePrefix(sb, format, bold, italic, underline, strikethrough);

        int len = clean.length();
        for (int i = 0; i < len; i++) {
            char ch = clean.charAt(i);
            float hue = (len > 1) ? (float) i / (float) len : 0.0f;
            int col = hsbToRgb(hue);
            sb.append(formatColor(col, format));
            sb.append(ch);
        }
        return sb.toString();
    }

    public static String applyRandomGradient(String text, Format format,
                                             boolean bold, boolean italic, boolean underline, boolean strikethrough) {
        Random rnd = new Random();
        int c1 = rnd.nextInt(0xFFFFFF + 1);
        int c2 = rnd.nextInt(0xFFFFFF + 1);
        return applyGradient(text, c1, c2, format, bold, italic, underline, strikethrough);
    }

    private static void appendStylePrefix(StringBuilder sb, Format format, boolean bold, boolean italic, boolean underline, boolean strikethrough) {
        char prefix = (format == Format.VANILLA_SECTION) ? '§' : '&';
        if (bold) sb.append(prefix).append('l');
        if (italic) sb.append(prefix).append('o');
        if (underline) sb.append(prefix).append('n');
        if (strikethrough) sb.append(prefix).append('m');
    }

    private static String formatColor(int rgb, Format format) {
        String hex = String.format("%06X", rgb & 0xFFFFFF);
        return switch (format) {
            case SPIGOT_AMPERSAND -> "&#" + hex;
            case MINECRAFT_AMPERSAND -> String.format("&x&%c&%c&%c&%c&%c&%c",
                    hex.charAt(0), hex.charAt(1), hex.charAt(2), hex.charAt(3), hex.charAt(4), hex.charAt(5));
            case VANILLA_SECTION -> String.format("§x§%c§%c§%c§%c§%c§%c",
                    hex.charAt(0), hex.charAt(1), hex.charAt(2), hex.charAt(3), hex.charAt(4), hex.charAt(5));
        };
    }

    public static Text parseFormatting(String input) {
        if (input == null || input.isEmpty()) return Text.literal("");

        MutableText result = Text.literal("");
        Style currentStyle = Style.EMPTY;

        int i = 0;
        int len = input.length();

        while (i < len) {
            char c = input.charAt(i);
            if (c == '&' || c == '§') {
                if (i + 1 < len) {
                    char next = input.charAt(i + 1);

                    // &#RRGGBB
                    if (next == '#') {
                        if (i + 8 <= len) {
                            String hex = input.substring(i + 2, i + 8);
                            if (hex.matches("(?i)[0-9a-f]{6}")) {
                                int rgb = Integer.parseInt(hex, 16);
                                currentStyle = currentStyle.withColor(TextColor.fromRgb(rgb));
                                i += 8;
                                continue;
                            }
                        }
                    }

                    // &x&R&R&G&G&B&B или §x§R...
                    if (next == 'x' || next == 'X') {
                        if (i + 14 <= len) {
                            StringBuilder hex = new StringBuilder();
                            boolean ok = true;
                            for (int k = 0; k < 6; k++) {
                                int idx = i + 2 + k * 2;
                                char pre = input.charAt(idx);
                                if (pre != '&' && pre != '§') { ok = false; break; }
                                hex.append(input.charAt(idx + 1));
                            }
                            if (ok && hex.toString().matches("(?i)[0-9a-f]{6}")) {
                                int rgb = Integer.parseInt(hex.toString(), 16);
                                currentStyle = currentStyle.withColor(TextColor.fromRgb(rgb));
                                i += 14;
                                continue;
                            }
                        }
                    }

                    // Обычные коды 0-9a-fk-or
                    Formatting fmt = Formatting.byCode(Character.toLowerCase(next));
                    if (fmt != null) {
                        if (fmt == Formatting.RESET) {
                            currentStyle = Style.EMPTY;
                        } else if (fmt.isColor()) {
                            currentStyle = currentStyle.withColor(fmt);
                        } else {
                            switch (fmt) {
                                case BOLD -> currentStyle = currentStyle.withBold(true);
                                case ITALIC -> currentStyle = currentStyle.withItalic(true);
                                case UNDERLINE -> currentStyle = currentStyle.withUnderline(true);
                                case STRIKETHROUGH -> currentStyle = currentStyle.withStrikethrough(true);
                                case OBFUSCATED -> currentStyle = currentStyle.withObfuscated(true);
                                default -> {}
                            }
                        }
                        i += 2;
                        continue;
                    }
                }
                result.append(Text.literal(String.valueOf(c)).setStyle(currentStyle));
                i++;
            } else {
                result.append(Text.literal(String.valueOf(c)).setStyle(currentStyle));
                i++;
            }
        }
        return result;
    }
}
