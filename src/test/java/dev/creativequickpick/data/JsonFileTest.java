package dev.creativequickpick.data;

import com.google.gson.JsonParseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class JsonFileTest {
    @TempDir Path root;

    private JsonFile<Settings> open() {
        return new JsonFile<>(root.resolve("settings.json"), Settings.class);
    }

    @Test
    void preservesCorruptFileAndRestoresPreviousVersion() throws IOException {
        var file = open();
        var settings = new Settings();
        settings.size = Settings.Size.MEDIUM;
        file.save(settings);
        settings.size = Settings.Size.SMALL;
        file.save(settings);
        assertEquals(Settings.Size.SMALL, open().load(Settings::new, Settings::normalize).size);
        Files.writeString(root.resolve("settings.json"), "{broken");
        assertEquals(Settings.Size.MEDIUM, open().load(Settings::new, Settings::normalize).size);
        assertEquals(Settings.Size.MEDIUM, open().load(Settings::new, Settings::normalize).size);
        try (var files = Files.list(root)) {
            Path preserved = files.filter(p -> p.toString().contains(".corrupt-")).findFirst().orElseThrow();
            assertEquals("{broken", Files.readString(preserved));
        }
    }

    @Test
    void invalidDocumentFallsBackToDefaultsAndSavesNormally() throws IOException {
        Files.writeString(root.resolve("settings.json"), "{}");
        var file = open();
        Settings settings = file.load(Settings::new, value -> { throw new JsonParseException("invalid"); });
        assertEquals(80, settings.opacity);
        settings.remember = false;
        file.save(settings);
        assertFalse(open().load(Settings::new, Settings::normalize).remember);
        try (var files = Files.list(root)) {
            assertFalse(files.anyMatch(p -> p.toString().endsWith(".tmp")));
        }
    }

    @Test
    void futureVersionsStayIntact() throws IOException {
        String future = "{\"version\":2,\"categories\":[]}";
        Path path = Files.writeString(root.resolve("categories.json"), future);
        var file = new JsonFile<>(path, Settings.class);
        file.load(Settings::new, value -> { throw new UnsupportedOperationException("future"); });
        assertFalse(file.error().isEmpty());
        file.save(new Settings());
        assertEquals(future, Files.readString(path));
    }

    @Test
    void preferencesLoadMissingDefaultsAndReset() throws IOException {
        Files.writeString(root.resolve("settings.json"), "{\"size\":\"SMALL\",\"opacity\":185}");
        Settings settings = open().load(Settings::new, Settings::normalize);
        assertEquals(Settings.Size.SMALL, settings.size);
        assertEquals(Settings.Sort.VANILLA, settings.sort);
        assertEquals(100, settings.opacity);
        assertTrue(settings.pinyin);
        assertEquals(18, settings.slotSize);
        assertFalse(settings.sidebarCollapsed);
        settings.slotSize = 26;
        settings.sidebarCollapsed = true;
        settings.reset();
        open().save(settings);
        settings = open().load(Settings::new, Settings::normalize);
        assertEquals(Settings.Size.AUTO, settings.size);
        assertEquals(18, settings.slotSize);
        assertFalse(settings.sidebarCollapsed);
        assertEquals(80, settings.opacity);
        assertEquals(0xff784e, settings.accent);
        assertEquals(175, settings.duration);
        assertTrue(settings.globalSearch && settings.pinyin && settings.remember);
        assertEquals(Settings.RecipeSidebar.AUTO, settings.recipeSidebar);
    }

    @Test void recipeSidebarMigratesAndPersistsExplicitOptOut() throws IOException {
        Path path = root.resolve("settings.json");
        Files.writeString(path, "{\"reserveSpace\":false,\"slotSize\":23}");
        Settings automatic = open().load(Settings::new, Settings::normalize);
        assertEquals(Settings.RecipeSidebar.AUTO, automatic.recipeSidebar);
        assertEquals(23, automatic.slotSize);
        Files.writeString(path, "{\"reserveSpace\":true}");
        Settings settings = open().load(Settings::new, Settings::normalize);
        assertEquals(Settings.RecipeSidebar.RESERVE, settings.recipeSidebar);
        for (var choice : Settings.RecipeSidebar.values()) {
            settings.recipeSidebar = choice;
            open().save(settings);
            assertFalse(Files.readString(path).contains("reserveSpace"));
            assertEquals(choice, open().load(Settings::new, Settings::normalize).recipeSidebar);
        }
    }

    @Test
    void sortChoicePersistsAndFallsBackToVanilla() throws IOException {
        Settings settings = new Settings();
        for (var sort : Settings.Sort.values()) {
            settings.sort = sort;
            open().save(settings);
            assertEquals(sort, open().load(Settings::new, Settings::normalize).sort);
        }
        settings.reset();
        assertEquals(Settings.Sort.VANILLA, settings.sort);
        Files.writeString(root.resolve("settings.json"), "{\"sort\":\"UNKNOWN\",\"slotSize\":24}");
        Settings saved = open().load(Settings::new, Settings::normalize);
        assertEquals(Settings.Sort.VANILLA, saved.sort);
        assertEquals(24, saved.slotSize);
    }

    @Test
    void slotSizeAndCollapsedSidebarSurviveReopening() {
        Settings settings = new Settings();
        settings.sidebarCollapsed = true;
        for (int size = 12; size <= 28; size++) {
            settings.slotSize = size;
            open().save(settings);
            Settings saved = open().load(Settings::new, Settings::normalize);
            assertEquals(size, saved.slotSize);
            assertTrue(saved.sidebarCollapsed);
        }
    }

    @Test
    void clampsOutOfRangeSlotSizesOnLoad() throws IOException {
        Path path = root.resolve("settings.json");
        Files.writeString(path, "{\"slotSize\":-1}");
        assertEquals(12, open().load(Settings::new, Settings::normalize).slotSize);
        Files.writeString(path, "{\"slotSize\":99}");
        assertEquals(28, open().load(Settings::new, Settings::normalize).slotSize);
    }
}
