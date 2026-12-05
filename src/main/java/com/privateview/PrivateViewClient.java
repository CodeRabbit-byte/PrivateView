package com.privateview;

import com.privateview.ui.PrivateViewScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client-only entry point. Registers no packets, blocks or entities: nothing goes to a server. */
public class PrivateViewClient implements ClientModInitializer {
    public static final String MOD_ID = "privateview";
    public static final Logger LOGGER = LoggerFactory.getLogger("PrivateView");

    private static KeyBinding openKey;

    @Override
    public void onInitializeClient() {
        ScreenStore.load();

        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(                      // [E]
                "key.privateview.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT,
                KeyBinding.Category.create(Identifier.of(MOD_ID, "main"))));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (openKey.wasPressed()) {
                if (mc.currentScreen == null && mc.world != null) mc.setScreen(new PrivateViewScreen());
            }
            ScreenManager.tick(mc);
        });

        WorldRenderEvents.AFTER_ENTITIES.register(ScreenRenderer::render);

        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> ScreenManager.unloadAll());
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            ScreenManager.unloadAll();
            ScreenStore.saveNow();
        });
    }
}
