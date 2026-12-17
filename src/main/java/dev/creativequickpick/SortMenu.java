package dev.creativequickpick;

import dev.creativequickpick.Layout.Rect;
import dev.creativequickpick.data.Settings.Sort;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.util.Locale;

/** A transient menu. Only a confirmed choice changes the catalogue or its saved preference. */
final class SortMenu {
    private static final int WHITE = 0xfff4f6f6, MUTED = 0xffbac1c3, LINE = 0xff536169;
    private static final Sort[] MODES = Sort.values();
    private static final int[] SPECTRUM = {0xfffa7962, 0xffffc55b, 0xff74ce93, 0xff71afff, 0xffc994eb};
    private final Sort selected;
    private Sort focused;

    SortMenu(Sort selected) {
        this.selected = focused = selected;
    }

    Sort focused() { return focused; }

    Sort at(Layout layout, double x, double y) {
        for (Sort mode : MODES) if (layout.sortOption(mode).hit(x,y)) return mode;
        return null;
    }

    void move(Layout layout, double x, double y) {
        Sort row = at(layout,x,y);
        if (row != null) focused = row;
    }

    void step(int delta) {
        focused = MODES[Math.floorMod(focused.ordinal()+delta, MODES.length)];
    }

    static String label(Sort mode) {
        return I18n.get("quickpick.sort." + mode.name().toLowerCase(Locale.ROOT));
    }

    static void renderButton(GuiGraphicsExtractor g, Font font, Rect r, Sort mode, boolean locked,
                             boolean open, boolean hover, int accent) {
        int x=r.x(), y=r.y(), right=x+r.w();
        boolean lit = open || (hover && !locked);
        int ink = locked ? MUTED : WHITE;
        g.fill(x,y,right,y+r.h(),lit ? 0x9040525a : 0x79080d11);
        g.outline(x,y,r.w(),r.h(),lit ? accent : 0x53646a6c);
        icon(g,font,mode,x+4,y+4,mode != Sort.VANILLA || lit ? accent : ink);
        String text = label(mode);
        if (font.width(text)<=r.w()-26) {
            g.text(font,text,x+16+(r.w()-26-font.width(text))/2,y+5,ink,false);
        }
        if (!locked) {
            for (int i=0;i<3;i++) {
                int py = y+(open ? 9-i : 7+i);
                g.fill(right-8+i,py,right-3-i,py+1,lit ? accent : MUTED);
            }
        }
    }

    void render(GuiGraphicsExtractor g, Font font, Layout layout, int accent) {
        Rect menu = layout.sortMenu();
        int x = menu.x(), y = menu.y(), right = x+menu.w(), bottom = y+menu.h();
        g.fill(x+2,y+2,right+2,bottom+2,0x8003080b);
        g.fill(x,y,right,bottom,0xff172024);
        g.outline(x,y,menu.w(),menu.h(),LINE);
        for (Sort mode : MODES) {
            Rect row = layout.sortOption(mode);
            int top = row.y(), end = top+row.h();
            boolean current = mode == selected;
            if (current || focused == mode) {
                int fill = current ? ((focused == mode ? 0x38000000 : 0x23000000) | (accent & 0xffffff)) : 0x25ffffff;
                g.fill(row.x(),top,right-2,end,fill);
            }
            if (current) {
                g.fill(row.x(),top+2,row.x()+2,end-2,accent);
                for (int i=0;i<7;i++) {
                    int py=top+10-Math.abs(i-2);
                    g.fill(right-15+i,py,right-14+i,py+2,accent);
                }
            }
            icon(g,font,mode,x+9,top+5,current ? accent : MUTED);
            g.text(font,label(mode),x+25,top+6,current || mode==focused ? WHITE : MUTED,false);
        }
    }

    private static void icon(GuiGraphicsExtractor g, Font font, Sort mode, int x, int y, int color) {
        switch (mode) {
            case VANILLA -> {
                for (int i=0;i<3;i++) g.fill(x,y+1+3*i,x+9-3*i,y+2+3*i,color);
            }
            case COLOR -> {
                for (int i=0;i<SPECTRUM.length;i++) g.fill(x+2*i,y+1,x+2*i+2,y+8,SPECTRUM[i]);
            }
            case TYPE -> {
                for (int i=0;i<4;i++) {
                    int xx=x+5*(i%2), yy=y+5*(i/2);
                    g.fill(xx,yy,xx+4,yy+4,color);
                }
            }
            case NAME -> g.text(font,"A",x+2,y+1,color,false);
        }
    }
}
