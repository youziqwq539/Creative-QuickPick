package dev.creativequickpick;

import dev.creativequickpick.data.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class LayoutTest {
    @ParameterizedTest
    @CsvSource({"320,240","427,240","640,360","640,480","1280,720"})
    void modButtonsAbovePanel(int width, int height) {
        Settings settings = new Settings();
        for (boolean collapsed : new boolean[]{false,true}) {
            settings.sidebarCollapsed = collapsed;
            Layout base = Layout.fit(width,height,settings,0,false);
            for (int toolbar : new int[]{30,58}) {
                Layout view = Layout.fit(width,height,settings,toolbar,false);
                assertTrue(view.top()>=toolbar && view.bottom()<=height);
                assertEquals(base.cols(),view.cols());
                assertTrue(view.rows()>0 && view.rows()<=base.rows());
                assertTrue(view.hotbar(8).y()+18<=height);
            }
        }
    }

    @Test void autoReservesBothJeiSidebarsAcrossGuiScales() {
        Settings s = new Settings();
        for (int width = 320; width <= 1280; width++) {
            for (int toolbar : new int[]{0, 30, 58}) {
                Layout view = Layout.fit(width, 240, s, toolbar, true);
                assertTrue(view.left() >= 54);
                assertTrue(width - view.right() >= 66);
                if (width >= 347) assertTrue(width - view.right() >= 84);
                if (width >= 470) assertTrue(width - view.right() >= 112);
                assertTrue(view.hotbar(8).x() + 18 <= view.end());
                assertTrue(view.top() >= toolbar && view.bottom() <= 240);
                assertEquals(-1, view.gridIndex(view.right() + 6, view.gy(), 0, false, 0));
            }
        }
    }

    @Test void explicitSidebarChoicesOverrideDetection() {
        Settings s = new Settings();
        Layout plain = Layout.fit(640, 360, s, 0, false);
        Layout withJei = Layout.fit(640, 360, s, 0, true);
        assertEquals(25, plain.cols());
        assertEquals(16, withJei.cols());
        s.recipeSidebar = Settings.RecipeSidebar.RESERVE;
        assertEquals(withJei, Layout.fit(640, 360, s, 0, false));
        s.recipeSidebar = Settings.RecipeSidebar.QUICK_PICK;
        assertEquals(plain, Layout.fit(640, 360, s, 0, true));
        s.reset();
        assertEquals(withJei, Layout.fit(640, 360, s, 0, true));
    }

    @ParameterizedTest
    @CsvSource({"12,37,21", "14,32,18", "16,28,15", "18,25,14", "22,20,11", "28,16,9"})
    void capacitiesAt640(int step, int cols, int rows) {
        Settings settings = new Settings();
        settings.slotSize = step;
        Layout expanded = Layout.fit(640,360,settings,0,false);
        assertEquals(cols,expanded.cols());
        assertEquals(rows,expanded.rows());
        assertEquals(450,expanded.bodyWidth());
        settings.sidebarCollapsed = true;
        Layout folded = Layout.fit(640,360,settings,0,false);
        assertEquals(29,folded.side());
        assertEquals(549/step,folded.cols());
        assertEquals(rows,folded.rows());
        assertEquals(expanded.panelWidth(),folded.panelWidth());
        assertEquals(expanded.left(),folded.left());
    }

    @Test void forcedCompactDoesNotOverwritePreference() {
        Settings s = new Settings();
        Layout narrow = Layout.fit(320,240,s,0,false);
        assertFalse(narrow.canFold());
        assertTrue(narrow.compact());
        assertFalse(s.sidebarCollapsed);
        assertFalse(Layout.fit(640,360,s,0,false).compact());
        s.sidebarCollapsed=true;
        assertTrue(Layout.fit(320,240,s,0,false).compact());
        assertTrue(Layout.fit(640,360,s,0,false).compact());
    }

    @Test void animationPreservesAnchorAndFixedInventory() {
        Settings s = new Settings();
        Layout base = Layout.fit(640,360,s,0,false);
        for (int size=12;size<=28;size++) {
            s.slotSize=size;
            Layout current = Layout.fit(640,360,s,0,false);
            for (int side=29; side<=current.expandedSide();side++) {
                Layout frame=current.withSide(side);
                assertEquals(base.withSide(side).inventory(45,0),frame.inventory(45,0));
                assertEquals(base.withSide(side).hotbar(8),frame.hotbar(8));
                for (int anchor : new int[]{0,75,615,997,999}) {
                    int first=frame.scrollFor(anchor,1000,false)*frame.cols();
                    assertTrue(first<=anchor && first+frame.rows()*frame.cols()>anchor);
                }
                for (int i : new int[]{0,frame.cols()-1,frame.cols()*frame.rows()-1}) {
                    Layout.Rect r=frame.cell(i,false,3);
                    assertEquals(i,frame.gridIndex(r.x(),r.y(),0,false,3));
                    assertEquals(i,frame.gridIndex(r.x()+size-1,r.y()+size-1,0,false,3));
                }
            }
        }
    }

    @Test void stableScaledCoordinates() {
        Settings s = new Settings();
        for (Settings.Size size : Settings.Size.values()) {
            s.size = size;
            for (boolean reserve : new boolean[]{false, true}) {
                s.recipeSidebar = reserve ? Settings.RecipeSidebar.RESERVE : Settings.RecipeSidebar.AUTO;
                for (boolean folded : new boolean[]{false, true}) {
                    s.sidebarCollapsed = folded;
                    for (int step=12;step<=28;step++) {
                        s.slotSize=step;
                        for (int w : new int[]{320,344,396,427,480,640,736,1024,1280,2560}) {
                            for (int h : new int[]{240,270,360,480,720,1080}) checkLayout(w,h,s);
                        }
                    }
                }
            }
        }
    }

    private static void checkLayout(int w,int h,Settings s) {
        Layout l = Layout.fit(w,h,s,0,false);
        assertTrue(l.left()>=0 && l.right()<=w && l.top()>=0 && l.bottom()<=h);
        assertTrue(l.cols()>0 && l.navRows()>0 && l.queryX()-l.gx()>=60);
        assertTrue(l.inventory(5,0).y()>=l.gy() && l.inventory(35,3).y()+18<l.hotY());
        assertTrue(l.hotbar(8).x()+18<=l.end());
        assertTrue(l.foldButton().x()+l.foldButton().w()<l.queryX());
        int start = l.canFold() ? l.foldButton().x() + l.foldButton().w() + 5 : l.gx();
        assertTrue(l.sortButton().x() - start >= 36);
        assertTrue(l.sortButton().x()+l.sortButton().w()<l.queryX());
        var menu = l.sortMenu();
        assertTrue(menu.x()>=l.gx() && menu.x()+menu.w()<=l.end());
        assertTrue(menu.y()+menu.h()<l.hotY()-15);
        int bottom = menu.y();
        for (var sort : Settings.Sort.values()) {
            var row = l.sortOption(sort);
            assertTrue(row.y()>=bottom && row.y()+row.h()<=menu.y()+menu.h());
            bottom=row.y()+row.h();
        }
        for (boolean saved : new boolean[]{false,true}) {
            int cols = saved ? 9 : l.cols(), step = saved ? 18 : s.slotSize;
            int rows = saved ? Math.min(9,l.bodyHeight()/18) : l.rows();
            int x = saved ? l.savedX() : l.gx();
            int count = saved ? 81 : 623;
            int row = l.rowLimit(count,saved);
            assertFalse(l.gridTrack(saved).hit(l.right(), l.gy()));
            assertTrue(x+cols*step<=l.end());
            assertTrue(l.gy()+rows*step+3<=l.hotY()-15);
            assertTrue(row*cols<count && (row+rows)*cols>=count);
            for (int offset=0; offset<=3; offset++) {
                int top=l.gy()+offset;
                for (int i : new int[]{0,cols-1,cols,cols*rows-1}) {
                    int xx=x+i%cols*step, yy=top+i/cols*step;
                    assertEquals(i+row*cols,l.gridIndex(xx,yy,row,saved,offset));
                    assertEquals(i+row*cols,l.gridIndex(xx+step-1,yy+step-1,row,saved,offset));
                }
                assertEquals(-1,l.gridIndex(x-1,top,row,saved,offset));
                assertEquals(-1,l.gridIndex(x,top-1,row,saved,offset));
                assertEquals(-1,l.gridIndex(x+cols*step,top,row,saved,offset));
                assertEquals(-1,l.gridIndex(x,top+rows*step,row,saved,offset));
            }
        }
    }
}
