/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/services/ThemeCandidateTest.java
Amac: Approved neutral theme and unchanged Turkuaz integration
Modul - Test Java
Version: 0.3.1
Aciklama: Actual ThemeService, settings repository, FlatLaf and Swing defaults
Bagimli Oldugu Katman: Service | View | Test
*/
package com.unizip.desktop.services;

import com.unizip.desktop.repositories.SettingsRepository;
import com.unizip.desktop.tools.FlatLafTool;
import com.unizip.desktop.tools.SimpleYamlTool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.swing.JButton;
import javax.swing.UIManager;
import java.awt.Color;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class ThemeCandidateTest {
    @TempDir Path tmp;

    @Test void modesAndLegacyAliasArePersistent() throws Exception {
        SettingsRepository repo = new SettingsRepository(tmp);
        ThemeService service = new ThemeService(new SimpleYamlTool(), repo);
        assertEquals("Turkuaz", service.activeThemeId());
        assertEquals(3, service.availableThemes().size());
        assertEquals(new Color(0x02A7B8), service.color("accent.primary"));
        assertTrue(service.activateTheme("dark"));
        assertEquals("dark", service.activeThemeMode());
        assertEquals(new Color(0x202020), service.color("window.background"));
        assertEquals(new Color(0x8EC5FF), service.color("accent.primary"));
        assertEquals(new Color(0x101B2A), service.primaryForeground());
        assertEquals(new Color(0x9BCBFF), service.focusColor());
        JButton button = new JButton("Example");
        service.applyButtonStyle(button, true);
        assertEquals(service.primaryForeground(), button.getForeground());
        repo.saveActiveThemeId("Dark");
        assertEquals("Dark", new ThemeService(new SimpleYamlTool(), repo).activeThemeId());
        assertTrue(service.activateTheme("Light"));
        assertEquals(new Color(0xF5F5F7), service.color("window.background"));
        assertEquals(new Color(0x005DB8), service.color("accent.primary"));
        assertFalse(service.activateTheme("nonexistent"));
        assertTrue(service.activateTheme("bandizip-classic"));
        assertEquals("Turkuaz", service.activeThemeId());
        assertEquals(new Color(0x02A7B8), service.color("accent.primary"));
    }

    @Test void swingDefaultsReapplyAndRestoreLegacy() {
        ThemeService service = new ThemeService(new SimpleYamlTool(), new SettingsRepository(tmp));
        FlatLafTool tool = new FlatLafTool();
        assertTrue(tool.install(service));
        assertTrue(service.activateTheme("Dark"));
        assertTrue(tool.install(service));
        assertTrue(UIManager.getLookAndFeel().getName().contains("Dark"));
        assertEquals(new Color(0x101B2A), UIManager.getColor("Button.default.foreground"));
        assertEquals(new Color(0xF5F5F5), UIManager.getColor("Button.foreground"));
        assertTrue(service.activateTheme("Light"));
        assertTrue(tool.install(service));
        assertEquals(new Color(0x005DB8), UIManager.getColor("Button.default.background"));
        assertTrue(service.activateTheme("Turkuaz"));
        assertTrue(tool.install(service));
        assertEquals(new Color(0x02A7B8), UIManager.getColor("Button.default.background"));
    }
}
