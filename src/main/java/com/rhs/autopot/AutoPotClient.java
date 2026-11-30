package com.rhs.autopot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public class AutoPotClient implements ClientModInitializer {

    // ---- settings (change in the GUI, saved to config/trsgokuautopot.properties) ----
    static float healBelow = 10.0f;        // health points, 10 = 5 hearts
    static int   throwCooldownTicks = 10;
    static int   restockDelayTicks = 3;
    static int   switchDelayTicks = 1;
    static boolean autoPotToggleMode = false; // false = key press looks down and throws once; true = key toggles health-trigger auto heal
    static int   lookHoldTicks = 3;           // how long the view stays looking down after a throw (0 = instant restore)

    static boolean autoPotOn = false;
    static boolean restockOn = false;
    private static int throwCooldown = 0;
    private static int restockCooldown = 0;
    private static int restorePitchTicks = 0;
    private static float savedPitch = 0f;
    private static boolean pendingThrow = false;
    private static int pendingPreviousSlot = -1;

    // Raw GLFW polling keeps these bindings out of Minecraft Controls.
    static int autoPotKeyCode = GLFW.GLFW_KEY_R;
    static int restockKeyCode = GLFW.GLFW_KEY_H;
    static int guiKeyCode = GLFW.GLFW_KEY_RIGHT_SHIFT;
    private boolean autoWasDown, restockWasDown, guiWasDown;
    private int throwStage = 0;

    @Override
    public void onInitializeClient() {
        loadConfig();


        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.interactionManager == null) return;

        long window = client.getWindow().getHandle();
        boolean autoDown = GLFW.glfwGetKey(window, autoPotKeyCode) == GLFW.GLFW_PRESS;
        boolean restockDown = GLFW.glfwGetKey(window, restockKeyCode) == GLFW.GLFW_PRESS;
        boolean guiDown = GLFW.glfwGetKey(window, guiKeyCode) == GLFW.GLFW_PRESS;
        if (client.currentScreen == null) {
            if (autoDown && !autoWasDown) {
                if (autoPotToggleMode) {
                    autoPotOn = !autoPotOn;
                    player.sendMessage(Text.literal("Auto Pot: " + (autoPotOn ? "ON" : "OFF")), true);
                } else throwPot(client, player, true);
            }
            if (restockDown && !restockWasDown) {
                restockOn = !restockOn;
                player.sendMessage(Text.literal("Potion Restock: " + (restockOn ? "ON" : "OFF")), true);
            }
            if (guiDown && !guiWasDown) client.setScreen(new SettingsScreen());
        }
        autoWasDown = autoDown; restockWasDown = restockDown; guiWasDown = guiDown;

        if (throwCooldown > 0) throwCooldown--;
        if (restockCooldown > 0) restockCooldown--;
        if (restorePitchTicks > 0) {
            restorePitchTicks--;
            if (restorePitchTicks == 0) player.setPitch(savedPitch);
        }

        // Send the potion-use packet on the tick after changing slot and pitch.
        // This gives Minecraft time to sync the selected hotbar slot and downward view first.
        if (pendingThrow && throwStage == 1) {
            // Slot and downward rotation have had one tick to be sent first.
            client.interactionManager.interactItem(player, Hand.MAIN_HAND);
            throwStage = 2;
        } else if (pendingThrow && throwStage == 2) {
            // Restore the previous hotbar slot only after the use action.
            player.getInventory().selectedSlot = pendingPreviousSlot;
            pendingThrow = false;
            throwStage = 0;
            if (lookHoldTicks > 0) restorePitchTicks = lookHoldTicks;
            else { player.setPitch(savedPitch); restorePitchTicks = 0; }
        }

        if (autoPotToggleMode && autoPotOn) handleAutoPot(client, player);
        if (restockOn) handleRestock(client, player);
    }

    // ---------- Auto Pot ----------
    private void handleAutoPot(MinecraftClient client, ClientPlayerEntity player) {
        if (player.getHealth() > healBelow) return;
        throwPot(client, player, false);
    }

    // Looks down, throws one healing splash potion from the hotbar, then restores the view.
    private void throwPot(MinecraftClient client, ClientPlayerEntity player, boolean manual) {
        if (client.currentScreen != null) return;
        if (throwCooldown > 0) return;

        int slot = findHealingSplashInHotbar(player);
        if (slot == -1) {
            if (manual) player.sendMessage(Text.literal("No healing splash potion in hotbar"), true);
            return;
        }

        int previousSlot = player.getInventory().selectedSlot;
        if (restorePitchTicks == 0 && !pendingThrow) savedPitch = player.getPitch();

        // Change slot and aim down now; use the potion on the next client tick so
        // the selected-slot and rotation updates are sent before the use packet.
        pendingPreviousSlot = previousSlot;
        player.getInventory().selectedSlot = slot;
        player.setPitch(90.0f);
        pendingThrow = true;
        throwStage = 1;
        throwCooldown = throwCooldownTicks;
    }

    private static int findHealingSplashInHotbar(ClientPlayerEntity player) {
        for (int i = 0; i < 9; i++) {
            if (isHealingSplash(player.getInventory().getStack(i))) return i;
        }
        return -1;
    }

    private static boolean isHealingSplash(ItemStack stack) {
        if (stack.isEmpty() || !stack.isOf(Items.SPLASH_POTION)) return false;
        PotionContentsComponent contents = stack.get(DataComponentTypes.POTION_CONTENTS);
        if (contents == null) return false;
        for (StatusEffectInstance effect : contents.getEffects()) {
            if (effect.getEffectType().equals(StatusEffects.INSTANT_HEALTH)) return true;
        }
        return false;
    }

    // ---------- Potion Restock ----------
    private void handleRestock(MinecraftClient client, ClientPlayerEntity player) {
        // only while your own inventory screen is open
        if (!(client.currentScreen instanceof InventoryScreen)) return;
        if (!(player.currentScreenHandler instanceof PlayerScreenHandler handler)) return;
        if (restockCooldown > 0) return;

        int emptyHotbar = -1;
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getStack(i).isEmpty()) { emptyHotbar = i; break; }
        }
        if (emptyHotbar == -1) return;

        // main inventory slots in PlayerScreenHandler are 9..35
        for (int s = 9; s < 36; s++) {
            if (isHealingSplash(handler.getSlot(s).getStack())) {
                client.interactionManager.clickSlot(handler.syncId, s, emptyHotbar, SlotActionType.SWAP, player);
                restockCooldown = restockDelayTicks;
                return;
            }
        }
    }

    // ---------- Config ----------
    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("trsgokuautopot.properties");
    }

    static void loadConfig() {
        try {
            Path p = configPath();
            if (!Files.exists(p)) return;
            Properties props = new Properties();
            try (var in = Files.newInputStream(p)) { props.load(in); }
            healBelow = Math.max(1f, Math.min(20f, Float.parseFloat(props.getProperty("healBelow", "10"))));
            throwCooldownTicks = Math.max(2, Math.min(40, Integer.parseInt(props.getProperty("throwCooldownTicks", "10"))));
            restockDelayTicks = Math.max(1, Math.min(20, Integer.parseInt(props.getProperty("restockDelayTicks", "3"))));
            switchDelayTicks = Math.max(0, Math.min(10, Integer.parseInt(props.getProperty("switchDelayTicks", "1"))));
            lookHoldTicks = Math.max(0, Math.min(10, Integer.parseInt(props.getProperty("lookHoldTicks", "3"))));
            autoPotToggleMode = Boolean.parseBoolean(props.getProperty("autoPotToggleMode", "false"));
            autoPotKeyCode = Integer.parseInt(props.getProperty("autoPotKeyCode", Integer.toString(GLFW.GLFW_KEY_R)));
            restockKeyCode = Integer.parseInt(props.getProperty("restockKeyCode", Integer.toString(GLFW.GLFW_KEY_H)));
            guiKeyCode = Integer.parseInt(props.getProperty("guiKeyCode", Integer.toString(GLFW.GLFW_KEY_RIGHT_SHIFT)));
        } catch (Exception ignored) {
            // bad or missing config: keep defaults
        }
    }

    static void saveConfig() {
        try {
            Properties props = new Properties();
            props.setProperty("healBelow", Float.toString(healBelow));
            props.setProperty("throwCooldownTicks", Integer.toString(throwCooldownTicks));
            props.setProperty("restockDelayTicks", Integer.toString(restockDelayTicks));
            props.setProperty("switchDelayTicks", Integer.toString(switchDelayTicks));
            props.setProperty("lookHoldTicks", Integer.toString(lookHoldTicks));
            props.setProperty("autoPotToggleMode", Boolean.toString(autoPotToggleMode));
            props.setProperty("autoPotKeyCode", Integer.toString(autoPotKeyCode));
            props.setProperty("restockKeyCode", Integer.toString(restockKeyCode));
            props.setProperty("guiKeyCode", Integer.toString(guiKeyCode));
            try (var out = Files.newOutputStream(configPath())) { props.store(out, "Auto Pot & Restock"); }
        } catch (Exception ignored) {
        }
    }
}
