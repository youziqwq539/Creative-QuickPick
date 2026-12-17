package dev.creativequickpick;

import com.mojang.blaze3d.platform.InputConstants;
import dev.creativequickpick.Layout.Rect;
import dev.creativequickpick.data.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.regex.Pattern;

/** Modal controls. The host persists the edited preferences and reflows its grid on close. */
public final class SettingsPanel {
    private static final int WIDTH = 292, HEIGHT = 224, ROW = 18, CONTROLS = 153;
    private static final int THUMB = 9, TRACK = CONTROLS - THUMB;
    private static final int TEXT = 0xfff5f6f7, MUTED = 0xffc4cbd1;
    private static final String[] LABELS = {
            "size", "slot_size", "opacity", "color", "duration", "space", "pinyin", "scope", "remember"
    };
    private static final int[] SWATCHES = { 0xff784e, 0xf5c650, 0x62dcaa, 0x6daaff, 0xc393ff };
    private static final Pattern HEX = Pattern.compile("#?[0-9a-fA-F]{0,6}");
    private final Font font = Minecraft.getInstance().font;
    private final Settings settings;
    private final int width, height, left, top, controls;
    private final EditBox color;
    private final Rect slider, colorBox, done, close;
    private boolean dragging;
    private final List<Button> buttons = new ArrayList<>();

    private record Button(Rect area, String label, BooleanSupplier selected, Runnable action) {}

    public SettingsPanel(Settings settings, int screenWidth, int screenHeight) {
        this.settings = settings;
        width = screenWidth;
        height = screenHeight;
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        controls = left + WIDTH - 12 - CONTROLS;
        close = new Rect(left + WIDTH - 26, top + 4, 17, 16);
        done = new Rect(left + WIDTH - 86, top + HEIGHT - 28, 74, 18);
        slider = new Rect(controls, row(1), CONTROLS, 16);
        colorBox = new Rect(controls + 90, row(3), CONTROLS - 90, 16);
        color = new EditBox(font, colorBox.x() + 6, colorBox.y() + 4, colorBox.w() - 10, 10,
                Component.translatable("quickpick.options.color"));
        color.setBordered(false);
        color.setTextShadow(false);
        color.setMaxLength(7);
        color.setResponder(value -> {
            String digits = value.startsWith("#") ? value.substring(1) : value;
            boolean valid = digits.length() == 6 && HEX.matcher(value).matches();
            if (valid) settings.accent = Integer.parseInt(digits, 16);
            color.setTextColor(valid ? TEXT : 0xffffa68d);
        });
        updateColor();

        choices(0, () -> settings.size.ordinal(), i -> settings.size = Settings.Size.values()[i],
                "auto", "medium", "small");
        stepper(2, delta -> settings.opacity = Math.clamp(settings.opacity + delta * 5, 10, 100));
        stepper(4, delta -> settings.duration = Math.clamp(settings.duration + delta * 25, 0, 2000));
        choices(5, () -> settings.recipeSidebar.ordinal(), i -> settings.recipeSidebar = Settings.RecipeSidebar.values()[i],
                "auto", "priority", "reserve");
        choices(6, () -> settings.pinyin ? 0 : 1, i -> settings.pinyin = i == 0, "on", "off");
        choices(7, () -> settings.globalSearch ? 0 : 1, i -> settings.globalSearch = i == 0,
                "global", "category");
        choices(8, () -> settings.remember ? 0 : 1, i -> settings.remember = i == 0, "on", "off");
        buttons.add(new Button(new Rect(left + 12, done.y(), 89, done.h()), text("reset"), () -> false, () -> {
            settings.reset();
            updateColor();
        }));
    }

    private static String text(String key) {
        return I18n.get("quickpick.options." + key);
    }

    private int row(int i) {
        return top + 27 + i * ROW;
    }

    private void choices(int row, IntSupplier current, IntConsumer select, String... keys) {
        for (int i = 0; i < keys.length; i++) {
            int index = i;
            int x = (CONTROLS + 2) * index / keys.length;
            int end = (CONTROLS + 2) * (index + 1) / keys.length - 2;
            buttons.add(new Button(new Rect(controls + x, row(row), end - x, 16), text(keys[i]),
                    () -> current.getAsInt() == index, () -> select.accept(index)));
        }
    }

    private void stepper(int row, IntConsumer adjust) {
        buttons.add(new Button(new Rect(controls, row(row), 24, 16), "-", () -> false, () -> adjust.accept(-1)));
        buttons.add(new Button(new Rect(controls + CONTROLS - 24, row(row), 24, 16),
                "+", () -> false, () -> adjust.accept(1)));
    }

    private Rect swatch(int index) {
        return new Rect(controls + index * 17, row(3), 15, 16);
    }

    private void updateColor() {
        color.setValue(String.format(Locale.ROOT, "#%06X", settings.accent));
    }

    public void render(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial, Layout preview) {
        int accent = 0xff000000 | settings.accent;
        g.fill(0, 0, width, height, 0x9906090d);
        g.fill(left, top, left + WIDTH, top + HEIGHT, 0xcc14181e);
        g.outline(left, top, WIDTH, HEIGHT, 0xff464d55);
        g.fill(left + 1, top + 1, left + 4, top + 23, accent);
        g.text(font, text("title"), left + 12, top + 8, TEXT, false);
        g.centeredText(font, "×", close.x() + 8, close.y() + 4, close.hit(mouseX, mouseY) ? accent : MUTED);
        g.fill(left + 1, top + 23, left + WIDTH - 1, top + 24, 0x35ffffff);
        for (int i = 0; i < LABELS.length; i++) {
            g.text(font, text(LABELS[i]), left + 12, row(i) + 4, MUTED, false);
        }
        for (Button button : buttons) {
            Rect r = button.area();
            boolean selected = button.selected().getAsBoolean();
            boolean hover = r.hit(mouseX, mouseY);
            int fill = selected ? 0x48000000 | settings.accent : hover ? 0x38ffffff : 0x16ffffff;
            g.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), fill);
            if (selected) g.fill(r.x(), r.y() + r.h() - 2, r.x() + r.w(), r.y() + r.h(), accent);
            if (hover) g.outline(r.x(), r.y(), r.w(), r.h(), 0x80ffffff);
            g.centeredText(font, button.label(), r.x() + r.w() / 2, r.y() + (r.h() - 8) / 2,
                    selected || hover ? TEXT : MUTED);
        }
        drawSlider(g, mouseX, mouseY, accent);
        g.centeredText(font, settings.opacity + "%", controls + CONTROLS / 2, row(2) + 4, TEXT);
        String duration = settings.duration == 0 ? text("off") : settings.duration + " ms";
        g.centeredText(font, duration, controls + CONTROLS / 2, row(4) + 4, TEXT);
        for (int i = 0; i < SWATCHES.length; i++) {
            Rect r = swatch(i);
            g.fill(r.x() + 2, r.y() + 2, r.x() + r.w() - 2, r.y() + r.h() - 2, 0xff000000 | SWATCHES[i]);
            if (settings.accent == SWATCHES[i] || r.hit(mouseX, mouseY)) {
                g.outline(r.x(), r.y(), r.w(), r.h(), TEXT);
            }
        }
        g.fill(colorBox.x(), colorBox.y(), colorBox.x() + colorBox.w(), colorBox.y() + colorBox.h(), 0x99000000);
        g.outline(colorBox.x(), colorBox.y(), colorBox.w(), colorBox.h(), color.isFocused() ? accent : 0xff555e65);
        color.extractRenderState(g, mouseX, mouseY, partial);

        g.fill(left + 1, done.y() - 7, left + WIDTH - 1, done.y() - 6, 0x35ffffff);
        String capacity = I18n.get("quickpick.options.capacity", preview.cols(), preview.cols() * preview.rows());
        g.centeredText(font, capacity, left + 153, done.y() + 5, MUTED);
        g.fill(done.x(), done.y(), done.x() + done.w(), done.y() + done.h(), accent);
        if (done.hit(mouseX, mouseY)) g.outline(done.x(), done.y(), done.w(), done.h(), TEXT);
        int brightness = (settings.accent >> 16) * 299 + (settings.accent >> 8 & 255) * 587 + (settings.accent & 255) * 114;
        String label = text("done");
        g.text(font, label, done.x() + (done.w() - font.width(label)) / 2, done.y() + 5,
                brightness > 140000 ? 0xff11161a : TEXT, false);
    }

    private void drawSlider(GuiGraphicsExtractor g, int mouseX, int mouseY, int accent) {
        int percent = Math.round(settings.slotSize * 100f / Settings.DEFAULT_SLOT_SIZE);
        String value = settings.slotSize + "px  " + percent + "%";
        g.text(font, value, slider.x() - 7 - font.width(value), slider.y() + 4, TEXT, false);

        int y = slider.y() + slider.h() / 2;
        int start = slider.x() + THUMB / 2;
        int x = start + TRACK * (settings.slotSize - Settings.MIN_SLOT_SIZE)
                / (Settings.MAX_SLOT_SIZE - Settings.MIN_SLOT_SIZE);
        g.fill(start, y - 2, start + TRACK, y + 2, 0xff515964);
        g.fill(start, y - 2, x, y + 2, accent);
        int handle = dragging || slider.hit(mouseX, mouseY) ? TEXT : MUTED;
        g.fill(x - THUMB / 2, y - 6, x + THUMB / 2 + 1, y + 6, handle);
        g.fill(x - 2, y - 4, x + 3, y + 4, accent);
    }

    public boolean click(MouseButtonEvent event, boolean doubleClick) {
        double x = event.x(), y = event.y();
        int button = event.button();
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        dragging = false;
        if (close.hit(x, y) || done.hit(x, y) || x < left || y < top || x >= left + WIDTH || y >= top + HEIGHT) {
            return true;
        }
        if (colorBox.hit(x, y)) {
            if (color.isFocused()) color.onClick(event, doubleClick);
            else {
                color.setFocused(true);
                color.moveCursorToEnd(false);
                color.setHighlightPos(0);
            }
            return false;
        }
        if (color.isFocused()) {
            color.setFocused(false);
            updateColor();
        }
        if (slider.hit(x, y)) {
            dragging = true;
            drag(x, y, button);
            return false;
        }
        for (int i = 0; i < SWATCHES.length; i++) {
            if (swatch(i).hit(x, y)) {
                settings.accent = SWATCHES[i];
                updateColor();
                return false;
            }
        }
        for (Button control : buttons) {
            if (control.area().hit(x, y)) {
                control.action().run();
                break;
            }
        }
        return false;
    }

    public void drag(double x, double y, int button) {
        if (!dragging || button != InputConstants.MOUSE_BUTTON_LEFT) return;
        double fraction = Math.clamp((x - slider.x() - THUMB / 2) / TRACK, 0.0, 1.0);
        settings.slotSize = Settings.MIN_SLOT_SIZE
                + (int) Math.round(fraction * (Settings.MAX_SLOT_SIZE - Settings.MIN_SLOT_SIZE));
    }

    public void release(double x, double y, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return;
        drag(x, y, button);
        dragging = false;
    }

    public boolean key(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) return true;
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            if (!color.isFocused()) return true;
            color.setFocused(false);
            updateColor();
        } else if (color.isFocused()) color.keyPressed(event);
        return false;
    }

    public void type(CharacterEvent event) {
        if (color.isFocused()) color.charTyped(event);
    }
}
