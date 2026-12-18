package dev.lumen.platform;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinDef.HDC;
import com.sun.jna.platform.win32.WinDef.HICON;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

import java.util.Arrays;
import java.util.List;

/**
 * Win32 calls that JNA's platform library does not expose.
 *
 * <p>Kept in one place so the ad-hoc bindings are easy to audit: shell icon extraction
 * ({@code SHGetFileInfo}), icon painting ({@code DrawIconEx}), the minimized-window check
 * ({@code IsIconic}) and session notifications ({@code WTSRegisterSessionNotification}).
 * Also includes DWM (Desktop Window Manager) APIs for liquid glass/Mica effects.
 */
public final class Win32Ext {

    private Win32Ext() {
    }

    interface Wtsapi32 extends StdCallLibrary {
        Wtsapi32 INSTANCE = Native.load("wtsapi32", Wtsapi32.class, W32APIOptions.DEFAULT_OPTIONS);

        boolean WTSRegisterSessionNotification(HWND window, int flags);

        boolean WTSUnRegisterSessionNotification(HWND window);
    }

    interface User32Ex extends StdCallLibrary {
        User32Ex INSTANCE = Native.load("user32", User32Ex.class, W32APIOptions.DEFAULT_OPTIONS);

        boolean IsIconic(HWND window);

        boolean DrawIconEx(HDC dc, int x, int y, HICON icon, int width, int height,
                           int step, WinDef.HBRUSH brush, int flags);

        boolean SetWindowPos(HWND window, HWND after, int x, int y, int cx, int cy, int flags);
    }

    interface Shell32Ex extends StdCallLibrary {
        Shell32Ex INSTANCE = Native.load("shell32", Shell32Ex.class, W32APIOptions.DEFAULT_OPTIONS);

        int SHParseDisplayName(WString name, Pointer context, com.sun.jna.ptr.PointerByReference pidl,
                               int attributes, Pointer outAttributes);
        WinDef.UINT_PTR SHGetFileInfo(Pointer pidl, int attributes, SHFILEINFO info, int size, int flags);
        WinDef.UINT_PTR SHGetFileInfo(WString path, int attributes, SHFILEINFO info,
                                      int size, int flags);
    }

    interface DwmApi extends Library {
        DwmApi INSTANCE = Native.load("dwmapi", DwmApi.class, W32APIOptions.DEFAULT_OPTIONS);

        int DwmExtendFrameIntoClientArea(HWND hwnd, MAWP.ByReference mwp);

        int DwmSetWindowAttribute(HWND hwnd, int attribute, Pointer value, int size);
    }

    @Structure.FieldOrder({"cxLeftWidth", "cxRightWidth", "cxTopHeight", "cxBottomHeight"})
    public static class MAWP extends Structure {
        public int cxLeftWidth;
        public int cxRightWidth;
        public int cxTopHeight;
        public int cxBottomHeight;

        public MAWP() {
            this.cxLeftWidth = 0;
            this.cxRightWidth = 0;
            this.cxTopHeight = -1;
            this.cxBottomHeight = 0;
        }

        public MAWP(int left, int right, int top, int bottom) {
            this.cxLeftWidth = left;
            this.cxRightWidth = right;
            this.cxTopHeight = top;
            this.cxBottomHeight = bottom;
        }

        public static class ByReference extends MAWP implements Structure.ByReference {
            public ByReference() {
                super();
            }

            public ByReference(int left, int right, int top, int bottom) {
                super(left, right, top, bottom);
            }
        }
    }

    @Structure.FieldOrder({"hIcon", "iIcon", "dwAttributes", "szDisplayName", "szTypeName"})
    public static final class SHFILEINFO extends Structure {
        public HICON hIcon;
        public int iIcon;
        public int dwAttributes;
        public char[] szDisplayName = new char[260];
        public char[] szTypeName = new char[80];
    }
}
