package net.custom.itemeditor.gui;

import net.custom.itemeditor.util.GradientUtils;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;

import java.util.Random;
import java.util.function.Consumer;

public class GradientDialogScreen extends Screen {

    private final Screen parent;
    private final String initialText;
    private final String initialStartHex;
    private final String initialEndHex;
    private final ItemStack previewStack;
    private final Consumer<String> callback;

    private TextFieldWidget inputTextField;
    private TextFieldWidget startHexField;
    private TextFieldWidget endHexField;
    private ButtonWidget formatButton;

    private boolean bold = false;
    private boolean italic = false;
    private boolean underline = false;
    private boolean strikethrough = false;
    private boolean rainbowMode = false;

    private ButtonWidget boldBtn;
    private ButtonWidget italicBtn;
    private ButtonWidget underlineBtn;
    private ButtonWidget strikethroughBtn;
    private ButtonWidget rainbowBtn;

    private GradientUtils.Format activeFormat = GradientUtils.Format.SPIGOT_AMPERSAND;

    public GradientDialogScreen(Screen parent, String initialText, Consumer<String> callback) {
        this(parent, initialText, null, "#FF512F", "#DD2476", callback);
    }

    public GradientDialogScreen(Screen parent, String initialText, ItemStack previewStack, Consumer<String> callback) {
        this(parent, initialText, previewStack, "#FF512F", "#DD2476", callback);
    }

    public GradientDialogScreen(Screen parent, String initialText, ItemStack previewStack,
                                String defaultStartHex, String defaultEndHex, Consumer<String> callback) {
        super(Text.literal("Конструктор градиента"));
        this.parent = parent;
        this.initialText = initialText != null ? initialText : "";
        this.previewStack = previewStack;
        this.initialStartHex = defaultStartHex != null ? defaultStartHex : "#FF512F";
        this.initialEndHex = defaultEndHex != null ? defaultEndHex : "#DD2476";
        this.callback = callback;
    }

    @Override
    protected void init() {
        super.init();

        int dialogWidth = 260;
        int dialogHeight = 224;
        int dialogX = (this.width - dialogWidth) / 2;
        int dialogY = (this.height - dialogHeight) / 2;

        String cleanText = GradientUtils.stripColorCodes(this.initialText);
        this.inputTextField = new TextFieldWidget(this.textRenderer, dialogX + 16, dialogY + 22, 228, 18, Text.literal("Текст"));
        this.inputTextField.setMaxLength(1024);
        this.inputTextField.setText(cleanText);
        this.addSelectableChild(this.inputTextField);

        this.startHexField = new TextFieldWidget(this.textRenderer, dialogX + 16, dialogY + 82, 110, 18, Text.literal("Начало"));
        this.startHexField.setMaxLength(7);
        this.startHexField.setText(initialStartHex.startsWith("#") ? initialStartHex : "#" + initialStartHex);
        this.addSelectableChild(this.startHexField);

        this.endHexField = new TextFieldWidget(this.textRenderer, dialogX + 134, dialogY + 82, 110, 18, Text.literal("Конец"));
        this.endHexField.setMaxLength(7);
        this.endHexField.setText(initialEndHex.startsWith("#") ? initialEndHex : "#" + initialEndHex);
        this.addSelectableChild(this.endHexField);

        // Пресеты: Ряд 1 (4 кнопки)
        int presetRow1Y = dialogY + 114;
        int pw = 53, gap = 4;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Закат"), b -> applyPreset("#FF512F", "#DD2476"))
                .dimensions(dialogX + 16, presetRow1Y, pw, 16).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Неон"), b -> applyPreset("#00F260", "#0575E6"))
                .dimensions(dialogX + 16 + (pw + gap), presetRow1Y, pw, 16).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Пламя"), b -> applyPreset("#F12711", "#F5AF19"))
                .dimensions(dialogX + 16 + (pw + gap) * 2, presetRow1Y, pw, 16).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Мистик"), b -> applyPreset("#8E2DE2", "#4A00E0"))
                .dimensions(dialogX + 16 + (pw + gap) * 3, presetRow1Y, pw, 16).build());

        // Пресеты: Ряд 2 (4 кнопки)
        int presetRow2Y = dialogY + 133;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Лазурь"), b -> applyPreset("#00C0FF", "#42E695"))
                .dimensions(dialogX + 16, presetRow2Y, pw, 16).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Золото"), b -> applyPreset("#FFA000", "#FFD700"))
                .dimensions(dialogX + 16 + (pw + gap), presetRow2Y, pw, 16).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("§dСлучайный"), b -> {
            Random rnd = new Random();
            applyPreset(String.format("#%06X", rnd.nextInt(0xFFFFFF + 1)),
                        String.format("#%06X", rnd.nextInt(0xFFFFFF + 1)));
        }).dimensions(dialogX + 16 + (pw + gap) * 2, presetRow2Y, pw, 16).build());
        this.rainbowBtn = ButtonWidget.builder(getRainbowText(), b -> {
            this.rainbowMode = !this.rainbowMode;
            updateStyleButtons();
        }).dimensions(dialogX + 16 + (pw + gap) * 3, presetRow2Y, pw, 16).build();
        this.addDrawableChild(this.rainbowBtn);

        // Начертание
        int styleRowY = dialogY + 154;
        int btnW = 54;
        this.boldBtn = ButtonWidget.builder(getBoldText(), b -> { this.bold = !this.bold; updateStyleButtons(); })
                .dimensions(dialogX + 16, styleRowY, btnW, 17).build();
        this.addDrawableChild(this.boldBtn);

        this.italicBtn = ButtonWidget.builder(getItalicText(), b -> { this.italic = !this.italic; updateStyleButtons(); })
                .dimensions(dialogX + 16 + (btnW + gap), styleRowY, btnW, 17).build();
        this.addDrawableChild(this.italicBtn);

        this.underlineBtn = ButtonWidget.builder(getUnderlineText(), b -> { this.underline = !this.underline; updateStyleButtons(); })
                .dimensions(dialogX + 16 + (btnW + gap) * 2, styleRowY, btnW, 17).build();
        this.addDrawableChild(this.underlineBtn);

        this.strikethroughBtn = ButtonWidget.builder(getStrikethroughText(), b -> { this.strikethrough = !this.strikethrough; updateStyleButtons(); })
                .dimensions(dialogX + 16 + (btnW + gap) * 3, styleRowY, btnW, 17).build();
        this.addDrawableChild(this.strikethroughBtn);

        // Формат
        int formatY = dialogY + 175;
        this.formatButton = ButtonWidget.builder(Text.literal("Формат: " + activeFormat.getDisplayName()), b -> {
            GradientUtils.Format[] values = GradientUtils.Format.values();
            activeFormat = values[(activeFormat.ordinal() + 1) % values.length];
            this.formatButton.setMessage(Text.literal("Формат: " + activeFormat.getDisplayName()));
        }).dimensions(dialogX + 16, formatY, 228, 16).build();
        this.addDrawableChild(this.formatButton);

        // Применить / Отмена
        int actionY = dialogY + 196;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Применить"), b -> applyAndClose())
                .dimensions(dialogX + 16, actionY, 110, 18).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Отмена"), b -> {
            if (this.client != null) this.client.setScreen(this.parent);
        }).dimensions(dialogX + 134, actionY, 110, 18).build());
    }

    private Text getBoldText() { return Text.literal(this.bold ? "§e§lЖирный" : "§7Жирный"); }
    private Text getItalicText() { return Text.literal(this.italic ? "§e§oКурсив" : "§7Курсив"); }
    private Text getUnderlineText() { return Text.literal(this.underline ? "§e§nПодчёрк." : "§7Подчёрк."); }
    private Text getStrikethroughText() { return Text.literal(this.strikethrough ? "§e§mЗачёрк." : "§7Зачёрк."); }
    private Text getRainbowText() { return Text.literal(this.rainbowMode ? "§a§lРадуга" : "§7Радуга"); }

    private void updateStyleButtons() {
        if (this.boldBtn != null) this.boldBtn.setMessage(getBoldText());
        if (this.italicBtn != null) this.italicBtn.setMessage(getItalicText());
        if (this.underlineBtn != null) this.underlineBtn.setMessage(getUnderlineText());
        if (this.strikethroughBtn != null) this.strikethroughBtn.setMessage(getStrikethroughText());
        if (this.rainbowBtn != null) this.rainbowBtn.setMessage(getRainbowText());
    }

    private void applyPreset(String start, String end) {
        if (this.startHexField != null) this.startHexField.setText(start);
        if (this.endHexField != null) this.endHexField.setText(end);
        this.rainbowMode = false;
        updateStyleButtons();
    }

    private void applyAndClose() {
        if (this.inputTextField == null || this.startHexField == null || this.endHexField == null) return;
        String text = this.inputTextField.getText();
        if (text.isEmpty()) {
            if (this.client != null) this.client.setScreen(this.parent);
            return;
        }

        String result;
        if (this.rainbowMode) {
            result = GradientUtils.applyRainbowGradient(text, activeFormat,
                    this.bold, this.italic, this.underline, this.strikethrough);
        } else {
            int startColor = GradientUtils.parseHex(startHexField.getText(), 0xFF512F);
            int endColor = GradientUtils.parseHex(endHexField.getText(), 0xDD2476);
            result = GradientUtils.applyGradient(text, startColor, endColor, activeFormat,
                    this.bold, this.italic, this.underline, this.strikethrough);
        }
        this.callback.accept(result);

        if (this.client != null) {
            this.client.setScreen(this.parent);
        }
    }

    private void drawOutline(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x, y, x + width, y + 1, color);
        context.fill(x, y + height - 1, x + width, y + height, color);
        context.fill(x, y + 1, x + 1, y + height - 1, color);
        context.fill(x + width - 1, y + 1, x + width, y + height - 1, color);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fillGradient(0, 0, this.width, this.height, 0x80101010, 0x95101010);

        int dialogWidth = 260;
        int dialogHeight = 224;
        int dialogX = (this.width - dialogWidth) / 2;
        int dialogY = (this.height - dialogHeight) / 2;

        context.fill(dialogX, dialogY, dialogX + dialogWidth, dialogY + dialogHeight, 0xE01E1E24);
        drawOutline(context, dialogX, dialogY, dialogWidth, dialogHeight, 0xFF6366F1);

        context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, dialogY + 7, 0xFFFFFFFF);

        this.inputTextField.render(context, mouseX, mouseY, delta);

        int startColor = GradientUtils.parseHex(startHexField.getText(), 0xFF512F);
        int endColor = GradientUtils.parseHex(endHexField.getText(), 0xDD2476);

        // Превью предмета справа
        if (previewStack != null && !previewStack.isEmpty()) {
            int boxX = dialogX + 204;
            int boxY = dialogY + 42;
            context.fill(boxX, boxY, boxX + 40, boxY + 20, 0x66000000);
            drawOutline(context, boxX, boxY, 40, 20, 0xFF6366F1);
            context.drawItem(previewStack, boxX + 2, boxY + 2);
            context.drawTextWithShadow(this.textRenderer, "§7ID", boxX + 19, boxY + 6, 0xAAAAAA);
        }

        // Интерактивный предпросмотр градиента
        String previewText = inputTextField.getText();
        if (!previewText.isEmpty()) {
            int charX = dialogX + 16;
            int maxX = (previewStack != null && !previewStack.isEmpty()) ? dialogX + 200 : dialogX + dialogWidth - 16;
            int len = previewText.length();
            for (int i = 0; i < len; i++) {
                char ch = previewText.charAt(i);
                int previewColor;
                if (this.rainbowMode) {
                    previewColor = GradientUtils.hsbToRgb(len > 1 ? (float) i / (float) len : 0f);
                } else {
                    float factor = (len > 1) ? (float) i / (float) (len - 1) : 0.0f;
                    previewColor = GradientUtils.interpolateColor(startColor, endColor, factor);
                }

                Style style = Style.EMPTY
                        .withColor(TextColor.fromRgb(previewColor))
                        .withBold(this.bold)
                        .withItalic(this.italic)
                        .withUnderline(this.underline)
                        .withStrikethrough(this.strikethrough);

                Text styledChar = Text.literal(String.valueOf(ch)).setStyle(style);
                context.drawTextWithShadow(this.textRenderer, styledChar, charX, dialogY + 44, 0xFFFFFFFF);

                charX += this.textRenderer.getWidth(styledChar);
                if (charX > maxX) break;
            }
        }

        // Полоса спектра
        int barWidth = 228;
        int barY = dialogY + 62;
        for (int i = 0; i < barWidth; i++) {
            float factor = (float) i / (float) barWidth;
            int col = this.rainbowMode
                    ? GradientUtils.hsbToRgb(factor)
                    : GradientUtils.interpolateColor(startColor, endColor, factor);
            context.fill(dialogX + 16 + i, barY, dialogX + 17 + i, barY + 4, 0xFF000000 | col);
        }

        context.drawTextWithShadow(this.textRenderer, Text.literal("Начальный HEX:"), dialogX + 16, dialogY + 72, 0xFFAAAAAA);
        context.drawTextWithShadow(this.textRenderer, Text.literal("Конечный HEX:"), dialogX + 134, dialogY + 72, 0xFFAAAAAA);

        this.startHexField.render(context, mouseX, mouseY, delta);
        this.endHexField.render(context, mouseX, mouseY, delta);

        context.drawTextWithShadow(this.textRenderer, Text.literal("Пресеты / Спец:"), dialogX + 16, dialogY + 104, 0xFFAAAAAA);

        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
