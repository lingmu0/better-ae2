package net.xuwu.betterae2.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Persists client-side sidebar preferences that are sent to the server when a screen opens. */
public final class SidebarSettingsStore
{
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE_NAME = "better_ae2-settings.json";
    private static final String SCREEN_BLACKLIST = "screenBlacklist";
    private static final List<String> DEFAULT_SCREEN_BLACKLIST = List.of(
            "appeng.*",
            "ae2:*",
            "com.wintercogs.beyonddimensions.*",
            "beyonddimensions:*",
            "refinedstorage:*grid*",
            "*TerminalScreen",
            "*TerminalGui",
            "*TerminalGUI",
            "*TerminalMenu",
            "*TerminalContainer"
    );

    private static boolean loaded;
    private static boolean playerShift;
    private static boolean containerShift;
    private static boolean sidebarHidden;
    private static boolean sidebarDisabled;
    private static boolean disableConflictingKeys;
    private static List<String> screenBlacklist = DEFAULT_SCREEN_BLACKLIST;
    private static List<Pattern> screenBlacklistPatterns = compileBlacklist(DEFAULT_SCREEN_BLACKLIST);

    private SidebarSettingsStore()
    {
    }

    public static synchronized Settings get()
    {
        loadIfNeeded();
        return new Settings(playerShift, containerShift, sidebarHidden, sidebarDisabled,
                disableConflictingKeys);
    }

    public static synchronized void set(boolean playerShiftEnabled, boolean containerShiftEnabled)
    {
        set(playerShiftEnabled, containerShiftEnabled, sidebarHidden(), sidebarDisabled(),
                disableConflictingKeys());
    }

    public static synchronized void set(boolean playerShiftEnabled, boolean containerShiftEnabled,
                                        boolean sidebarHiddenEnabled, boolean sidebarDisabledEnabled)
    {
        set(playerShiftEnabled, containerShiftEnabled, sidebarHiddenEnabled, sidebarDisabledEnabled,
                disableConflictingKeys());
    }

    public static synchronized void set(boolean playerShiftEnabled, boolean containerShiftEnabled,
                                        boolean sidebarHiddenEnabled, boolean sidebarDisabledEnabled,
                                        boolean disableConflictingKeysEnabled)
    {
        loadIfNeeded();
        playerShift = playerShiftEnabled;
        containerShift = containerShiftEnabled;
        sidebarHidden = sidebarHiddenEnabled;
        sidebarDisabled = sidebarDisabledEnabled;
        disableConflictingKeys = disableConflictingKeysEnabled;
        writeFile();
    }

    public static synchronized void setSidebarHidden(boolean hidden)
    {
        loadIfNeeded();
        sidebarHidden = hidden;
        writeFile();
    }

    public static synchronized void setSidebarDisabled(boolean disabled)
    {
        loadIfNeeded();
        sidebarDisabled = disabled;
        writeFile();
    }

    public static synchronized boolean sidebarHidden()
    {
        loadIfNeeded();
        return sidebarHidden;
    }

    public static synchronized boolean sidebarDisabled()
    {
        loadIfNeeded();
        return sidebarDisabled;
    }

    public static synchronized void setDisableConflictingKeys(boolean disabled)
    {
        loadIfNeeded();
        disableConflictingKeys = disabled;
        writeFile();
    }

    public static synchronized boolean disableConflictingKeys()
    {
        loadIfNeeded();
        return disableConflictingKeys;
    }

    public static synchronized boolean isScreenBlacklisted(Class<?> screenClass, AbstractContainerMenu menu)
    {
        loadIfNeeded();
        // Native AE2 menus already opt out of the real sidebar slots on both sides.
        if (menu != null && menu.getClass().getName().startsWith("appeng."))
        {
            return true;
        }
        if (matchesClass(screenClass) || (menu != null && matchesClass(menu.getClass())))
        {
            return true;
        }
        if (menu != null)
        {
            try
            {
                ResourceLocation id = BuiltInRegistries.MENU.getKey(menu.getType());
                return id != null && matchesBlacklist(id.toString());
            }
            catch (UnsupportedOperationException ignored)
            {
                // The inventory and some custom menus do not have a registered type.
            }
        }
        return false;
    }

    private static boolean matchesClass(Class<?> type)
    {
        for (Class<?> current = type; current != null; current = current.getSuperclass())
        {
            if (matchesBlacklist(current.getName()))
            {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesBlacklist(String name)
    {
        return screenBlacklistPatterns.stream().anyMatch(pattern -> pattern.matcher(name).matches());
    }

    private static List<Pattern> compileBlacklist(List<String> rules)
    {
        return rules.stream()
                .map(rule -> Pattern.compile(Pattern.quote(rule).replace("*", "\\E.*\\Q")))
                .toList();
    }

    private static void loadIfNeeded()
    {
        if (loaded)
        {
            return;
        }
        loaded = true;

        Path file = settingsFile();
        if (!Files.isRegularFile(file))
        {
            writeFile();
            return;
        }

        try
        {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject())
            {
                return;
            }
            JsonObject root = parsed.getAsJsonObject();
            if (root.has("playerShift"))
            {
                playerShift = root.get("playerShift").getAsBoolean();
            }
            if (root.has("containerShift"))
            {
                containerShift = root.get("containerShift").getAsBoolean();
            }
            if (root.has("sidebarHidden"))
            {
                sidebarHidden = root.get("sidebarHidden").getAsBoolean();
            }
            if (root.has("sidebarDisabled"))
            {
                sidebarDisabled = root.get("sidebarDisabled").getAsBoolean();
            }
            if (root.has("disableConflictingKeys"))
            {
                disableConflictingKeys = root.get("disableConflictingKeys").getAsBoolean();
            }
            JsonElement blacklist = root.get(SCREEN_BLACKLIST);
            if (blacklist == null)
            {
                root.addProperty("version", 4);
                root.add(SCREEN_BLACKLIST, GSON.toJsonTree(screenBlacklist));
                writeFile(root);
            }
            else if (blacklist.isJsonArray())
            {
                JsonArray array = blacklist.getAsJsonArray();
                List<String> rules = new ArrayList<>(array.size());
                for (JsonElement entry : array)
                {
                    if (entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isString()
                            && !entry.getAsString().isBlank())
                    {
                        rules.add(entry.getAsString().strip());
                    }
                }
                if (array.isEmpty() || !rules.isEmpty())
                {
                    screenBlacklist = List.copyOf(rules);
                    screenBlacklistPatterns = compileBlacklist(screenBlacklist);
                }
            }
        }
        catch (IOException | RuntimeException exception)
        {
            LOGGER.warn("Could not read Better AE2 sidebar settings from {}", file, exception);
        }
    }

    private static void writeFile()
    {
        JsonObject root = new JsonObject();
        root.addProperty("version", 4);
        root.addProperty("playerShift", playerShift);
        root.addProperty("containerShift", containerShift);
        root.addProperty("sidebarHidden", sidebarHidden);
        root.addProperty("sidebarDisabled", sidebarDisabled);
        root.addProperty("disableConflictingKeys", disableConflictingKeys);
        root.add(SCREEN_BLACKLIST, GSON.toJsonTree(screenBlacklist));
        writeFile(root);
    }

    private static void writeFile(JsonObject root)
    {
        Path file = settingsFile();
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try
        {
            Files.createDirectories(file.getParent());
            Files.writeString(temporary, GSON.toJson(root), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            try
            {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException ignored)
            {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        catch (IOException exception)
        {
            LOGGER.warn("Could not save Better AE2 sidebar settings to {}", file, exception);
        }
    }

    private static Path settingsFile()
    {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve(FILE_NAME);
    }

    public record Settings(boolean playerShift, boolean containerShift,
                           boolean sidebarHidden, boolean sidebarDisabled,
                           boolean disableConflictingKeys)
    {
    }
}
