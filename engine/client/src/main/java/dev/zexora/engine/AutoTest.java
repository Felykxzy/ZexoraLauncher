package dev.zexora.engine;

import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.world.CreateWorldScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * CI helper, active only when ZEXORA_AUTOTEST=1.
 * Instead of guessing mouse coordinates it presses the real menu buttons by their
 * translated labels: "Singleplayer" on the title screen, then "Create New World".
 */
public final class AutoTest {
    private static final Logger LOG = LoggerFactory.getLogger("ZexoraEngine");
    private static final boolean ON = "1".equals(System.getenv("ZEXORA_AUTOTEST"));
    private static final long WAIT_MS = 4000;

    private static Screen current;
    private static long shownAt;
    private static boolean pressed;
    private static boolean reportedMissing;

    private AutoTest() {}

    /** Called every frame a screen is rendered. */
    public static void onScreen(Screen screen) {
        if (!ON) return;
        if (screen != current) {
            current = screen;
            shownAt = System.currentTimeMillis();
            pressed = false;
            reportedMissing = false;
        }
        if (pressed || System.currentTimeMillis() - shownAt < WAIT_MS) return;

        String key;
        if (screen instanceof TitleScreen) key = "menu.singleplayer";
        else if (screen instanceof CreateWorldScreen) key = "selectWorld.create";
        else return;

        String label = Text.translatable(key).getString();
        List<String> seen = new ArrayList<>();
        for (Element element : screen.children()) {
            if (!(element instanceof ButtonWidget button)) continue;
            String text = button.getMessage().getString();
            seen.add(text);
            if (button.active && text.equals(label)) {
                pressed = true;
                LOG.info("Zexora AutoTest: pressing '{}' on {}", label, screen.getClass().getSimpleName());
                button.onPress();
                return;
            }
        }
        if (!reportedMissing) {
            reportedMissing = true;
            LOG.warn("Zexora AutoTest: button '{}' not found on {}; buttons: {}", label, screen.getClass().getSimpleName(), seen);
        }
    }
}
