/*
# 📄 Dosya Yolu: apps/desktop/src/main/java/com/unizip/desktop/tools/FlatLafTool.java
# 📌 Amac: FlatLaf Light gorunumu Bandizip Classic duzeni icin baslatmak
# 📌 Modul - FileType
# Version: 0.1.57
# Aciklama: native pencere dekorasyonu, koseli kontroller ve klasik acik tema varsayilanlari

Bagimli Oldugu Katman: Tool | View
*/
package com.unizip.desktop.tools;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import com.unizip.desktop.services.ThemeService;

public final class FlatLafTool {
    private static final String FLAT_LIGHT_CLASS = "com.formdev.flatlaf.FlatLightLaf";

    private final java.util.Set<String> paletteOverrideKeys = new java.util.HashSet<>();
    private static final String FLAT_DARK_CLASS = "com.formdev.flatlaf.FlatDarkLaf";

    public boolean install(String themeMode) {
        try {
            configureDefaults();
            UIManager.setLookAndFeel("dark".equalsIgnoreCase(themeMode) ? FLAT_DARK_CLASS : FLAT_LIGHT_CLASS);
            return true;
        } catch (Exception exception) {
            return installSystemFallback();
        }
    }

    /** Uses the same materialized palette as custom views. */
    public boolean install(ThemeService theme) {
        // Remove previously set developer overrides; LAF defaults are then restored for legacy Turkuaz.
        for (String key : paletteOverrideKeys) {
            UIManager.put(key, null);
        }
        paletteOverrideKeys.clear();
        boolean installed = install(theme.activeThemeMode());
        if ("Turkuaz".equals(theme.activeThemeId())) {
            return installed; // legacy Turkuaz exactly as before
        }
        for (String key : new String[]{"Panel", "RootPane", "OptionPane"}) {
            setColor(key + ".background", theme.color("window.background"));
        }
        for (String key : new String[]{"Button", "TextField", "TextArea", "PasswordField", "FormattedTextField",
                "ComboBox", "Spinner", "List", "Tree", "Table", "Menu", "MenuItem", "MenuBar", "PopupMenu",
                "CheckBox", "RadioButton", "TabbedPane", "ToolTip"}) {
            setColor(key + ".background", theme.color("panel.background"));
            setColor(key + ".foreground", theme.color("text.primary"));
        }
        for (String key : new String[]{"Table", "List", "Tree", "TextField", "TextArea", "ComboBox",
                "Menu", "MenuItem"}) {
            setColor(key + ".selectionBackground", theme.color("accent.primary"));
            setColor(key + ".selectionForeground", theme.primaryForeground());
        }
        setColor("Label.foreground", theme.color("text.primary"));
        setColor("TableHeader.background", theme.color("table.header.background"));
        setColor("TableHeader.foreground", theme.color("table.header.foreground"));
        setColor("Component.focusColor", theme.focusColor());
        setColor("Component.borderColor", theme.color("panel.border"));
        setColor("Component.focusedBorderColor", theme.focusColor());
        setColor("Button.default.background", theme.color("accent.primary"));
        setColor("Button.default.foreground", theme.primaryForeground());
        return installed;
    }

    private void setColor(String key, java.awt.Color color) {
        UIManager.put(key, new ColorUIResource(color));
        paletteOverrideKeys.add(key);
    }

    private void configureDefaults() {
        System.setProperty("flatlaf.useWindowDecorations", "false");
        JFrame.setDefaultLookAndFeelDecorated(false);
        JDialog.setDefaultLookAndFeelDecorated(false);

        UIManager.put("Button.arc", 0);
        UIManager.put("Component.arc", 0);
        UIManager.put("TextComponent.arc", 0);
        UIManager.put("ProgressBar.arc", 0);
        UIManager.put("ScrollBar.thumbArc", 0);
        UIManager.put("ScrollBar.trackArc", 0);
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.rowHeight", 28);
        UIManager.put("Tree.rowHeight", 24);
        UIManager.put("Component.focusColor", new java.awt.Color(2, 167, 184));
        UIManager.put("Component.borderColor", new java.awt.Color(209, 224, 231));
        UIManager.put("Button.default.background", new java.awt.Color(2, 167, 184));
        UIManager.put("Button.default.foreground", java.awt.Color.WHITE);
        UIManager.put("Table.selectionBackground", new java.awt.Color(2, 167, 184));
        UIManager.put("Table.selectionForeground", java.awt.Color.WHITE);
        UIManager.put("Tree.selectionBackground", new java.awt.Color(215, 244, 246));
        UIManager.put("Tree.selectionForeground", new java.awt.Color(16, 32, 51));
    }

    private boolean installSystemFallback() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            return false;
        } catch (Exception ignored) {
            return false;
        }
    }
}
