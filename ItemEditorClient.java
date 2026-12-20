package net.custom.itemeditor;

import net.custom.itemeditor.gui.ItemEditorScreen;
import net.custom.itemeditor.mixin.HandledScreenAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.RegistryOps;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.Merchant;
import net.minecraft.village.TradeOffer;
import net.minecraft.village.TradeOfferList;
import org.lwjgl.glfw.GLFW;

public class ItemEditorClient implements ClientModInitializer {

    private static KeyBinding openEditorKey;
    private static boolean xWasPressed = false;

    @Override
    public void onInitializeClient() {
        KeyBinding.Category category = KeyBinding.Category.create(
                Identifier.of("itemeditor", "main")
        );

        openEditorKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
            "key.itemeditor.open",
            InputUtil.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            category
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openEditorKey.wasPressed()) {
                if (client.player != null) {
                    client.setScreen(new ItemEditorScreen(client.player.getMainHandStack().copy()));
                }
            }

            if (client.currentScreen == null) {
                handleXInWorld(client);
            } else {
                handleXInContainer(client);
            }
        });
    }

    // ==========================================
    // X В МИРЕ (без открытых экранов)
    // ==========================================
    private static void handleXInWorld(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) {
            xWasPressed = false;
            return;
        }
        if (client.currentScreen != null) {
            xWasPressed = false;
            return;
        }

        boolean isXPressed = InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_X);
        if (isXPressed && !xWasPressed) {
            boolean isShift = isShiftHeld(client);
            HitResult hit = client.crosshairTarget;
            if (hit == null || hit.getType() == HitResult.Type.MISS) return;

            if (hit instanceof EntityHitResult entityHit) {
                handleEntityTarget(client, entityHit.getEntity(), isShift);
            } else if (hit instanceof BlockHitResult blockHit) {
                BlockPos pos = blockHit.getBlockPos();
                BlockEntity be = client.world.getBlockEntity(pos);
                if (be instanceof Inventory inventory) {
                    // Проверяем, есть ли вообще синхронизированные предметы на клиенте
                    boolean anyItem = false;
                    for (int i = 0; i < inventory.size(); i++) {
                        if (!inventory.getStack(i).isEmpty()) { anyItem = true; break; }
                    }

                    if (!anyItem) {
                        // В мультиплеере содержимое сундука не приходит клиенту, пока GUI не открыт
                        sendMessage(client, "§cКонтейнер не синхронизирован! Открой сундук (ПКМ) и нажми X / Shift+X");
                        return;
                    }

                    if (isShift) {
                        int copied = copyAllFromInventory(client, inventory);
                        reportBulk(client, copied);
                    } else {
                        copyFirstFromInventory(client, inventory);
                    }
                }
            }
        }
        xWasPressed = isXPressed;
    }

    private static void handleEntityTarget(MinecraftClient client, Entity entity, boolean isShift) {
        if (entity instanceof ItemEntity itemEntity) {
            ItemStack s = itemEntity.getStack().copy();
            if (!s.isEmpty() && instantGiveToFreeSlot(client, s)) {
                sendMessage(client, "§a✔ Скопировано: §f" + s.getName().getString() + " §7x" + s.getCount() + " §7[земля]");
            }
            return;
        }
        if (entity instanceof ItemFrameEntity frame) {
            ItemStack s = frame.getHeldItemStack().copy();
            if (!s.isEmpty() && instantGiveToFreeSlot(client, s)) {
                sendMessage(client, "§a✔ Скопировано: §f" + s.getName().getString() + " §7x" + s.getCount() + " §7[рамка]");
            }
            return;
        }
        if (entity instanceof LivingEntity living) {
            if (isShift) {
                int copied = 0;
                int skipped = 0;
                ItemStack main = living.getMainHandStack();
                if (!main.isEmpty()) { if (instantGiveToFreeSlot(client, main.copy())) copied++; else skipped++; }
                ItemStack off = living.getOffHandStack();
                if (!off.isEmpty()) { if (instantGiveToFreeSlot(client, off.copy())) copied++; else skipped++; }
                for (EquipmentSlot slot : new EquipmentSlot[]{
                        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                    ItemStack armor = living.getEquippedStack(slot);
                    if (!armor.isEmpty()) { if (instantGiveToFreeSlot(client, armor.copy())) copied++; else skipped++; }
                }
                if (copied > 0) reportBulk(client, copied);
                return;
            }

            ItemStack copied = living.getMainHandStack().copy();
            String src = "правая рука";
            if (copied.isEmpty()) { copied = living.getOffHandStack().copy(); src = "левая рука"; }
            if (copied.isEmpty()) {
                for (EquipmentSlot slot : new EquipmentSlot[]{
                        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                    ItemStack armor = living.getEquippedStack(slot).copy();
                    if (!armor.isEmpty()) { copied = armor; src = slotRu(slot); break; }
                }
            }
            if (copied.isEmpty() && entity instanceof Merchant merchant) {
                TradeOfferList offers = merchant.getOffers();
                if (offers != null && !offers.isEmpty()) {
                    TradeOffer offer = offers.get(0);
                    copied = offer.getSellItem().copy();
                    src = "сделка";
                    if (copied.isEmpty() && offer.getFirstBuyItem() != null) {
                        copied = offer.getFirstBuyItem().item().value().getDefaultStack();
                    }
                }
            }
            if (!copied.isEmpty() && instantGiveToFreeSlot(client, copied)) {
                sendMessage(client, "§a✔ Скопировано: §f" + copied.getName().getString() + " §7x" + copied.getCount() + " §7[" + src + "]");
            }
        }
    }

    private static void copyFirstFromInventory(MinecraftClient client, Inventory inventory) {
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (!s.isEmpty()) {
                if (instantGiveToFreeSlot(client, s.copy())) {
                    sendMessage(client, "§a✔ Скопировано: §f" + s.getName().getString() + " §7x" + s.getCount());
                }
                return;
            }
        }
    }

    private static int copyAllFromInventory(MinecraftClient client, Inventory inventory) {
        int copied = 0;
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (!s.isEmpty()) {
                if (instantGiveToFreeSlot(client, s.copy())) copied++;
            }
        }
        return copied;
    }

    // ==========================================
    // X В ОТКРЫТОМ КОНТЕЙНЕРЕ (GUI)
    // ==========================================
    private static void handleXInContainer(MinecraftClient client) {
        if (client == null || client.currentScreen == null || client.player == null) {
            xWasPressed = false;
            return;
        }
        if (!(client.currentScreen instanceof HandledScreen<?> handled)
                || client.currentScreen instanceof ItemEditorScreen) {
            xWasPressed = false;
            return;
        }

        boolean isXPressed = InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_X);
        if (isXPressed && !xWasPressed) {
            boolean isShift = isShiftHeld(client);

            if (isShift) {
                try {
                    ScreenHandler handler = ((HandledScreenAccessor) handled).getHandlerItemEditor();
                    if (handler == null) return;
                    int copied = 0;
                    int skipped = 0;
                    for (int i = 0; i < handler.slots.size(); i++) {
                        Slot slot = handler.slots.get(i);
                        if (slot.inventory instanceof PlayerInventory) continue;
                        ItemStack stack = slot.getStack();
                        if (stack.isEmpty()) continue;
                        if (instantGiveToFreeSlot(client, stack.copy())) copied++;
                        else skipped++;
                    }
                    if (copied == 0) {
                        sendMessage(client, "§cВ контейнере нет предметов для копирования");
                    } else {
                        String msg = "§a✔ Скопировано: §f" + copied + " §7предмет" + (copied == 1 ? "" : "ов");
                        if (skipped > 0) msg += " §c(не влезло: " + skipped + ")";
                        sendMessage(client, msg);
                    }
                } catch (Exception e) {
                    sendMessage(client, "§cОшибка: " + e.getMessage());
                }
            } else {
                Slot focused = ((HandledScreenAccessor) handled).getFocusedSlotItemEditor();
                if (focused != null && !focused.getStack().isEmpty()) {
                    if (instantGiveToFreeSlot(client, focused.getStack().copy())) {
                        sendMessage(client, "§a✔ Скопировано: §f" + focused.getStack().getName().getString() + " §7x" + focused.getStack().getCount());
                    }
                }
            }
        }
        xWasPressed = isXPressed;
    }

    private static boolean isShiftHeld(MinecraftClient client) {
        return InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_LEFT_SHIFT)
            || InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_RIGHT_SHIFT);
    }

    private static void reportBulk(MinecraftClient client, int copied) {
        if (copied == 0) {
            sendMessage(client, "§cНе удалось скопировать (нет места или нет креатива)");
            return;
        }
        sendMessage(client, "§a✔ Скопировано: §f" + copied + " §7предмет" + (copied == 1 ? "" : "ов"));
    }

    private static void sendMessage(MinecraftClient client, String text) {
        if (client.player != null) client.player.sendMessage(Text.literal(text), true);
    }

    private static String slotRu(EquipmentSlot slot) {
        if (slot == EquipmentSlot.HEAD) return "шлем";
        if (slot == EquipmentSlot.CHEST) return "нагрудник";
        if (slot == EquipmentSlot.LEGS) return "штаны";
        if (slot == EquipmentSlot.FEET) return "ботинки";
        return "броня";
    }

    public static void giveCreativeStack(MinecraftClient client, ItemStack stack) {
        if (client == null || client.player == null || client.interactionManager == null
                || stack == null || stack.isEmpty()) return;

        int selectedSlot = client.player.getInventory().getSelectedSlot();
        client.player.getInventory().setStack(selectedSlot, stack.copy());
        client.interactionManager.clickCreativeStack(stack.copy(), 36 + selectedSlot);
    }

    public static void giveCreativeStackToOffhand(MinecraftClient client, ItemStack stack) {
        if (client == null || client.player == null || client.interactionManager == null
                || stack == null || stack.isEmpty()) return;

        client.player.getInventory().setStack(40, stack.copy());
        client.interactionManager.clickCreativeStack(stack.copy(), 45);
    }

    public static boolean instantGiveToFreeSlot(MinecraftClient client, ItemStack stack) {
        if (client == null || client.player == null || client.interactionManager == null
                || stack == null || stack.isEmpty()) return false;

        if (!client.player.getAbilities().creativeMode) {
            sendMessage(client, "§cНужен креативный режим (/gm 1)!");
            return false;
        }

        int freeSlot = -1;
        for (int i = 0; i < 36; i++) {
            if (client.player.getInventory().getStack(i).isEmpty()) {
                freeSlot = i;
                break;
            }
        }
        if (freeSlot == -1) return false;

        client.player.getInventory().setStack(freeSlot, stack.copy());
        int screenSlot = (freeSlot < 9) ? (36 + freeSlot) : freeSlot;
        client.interactionManager.clickCreativeStack(stack.copy(), screenSlot);
        return true;
    }

    public static void copyToClipboard(MinecraftClient client, ItemStack stack) {
        if (client == null || stack == null || stack.isEmpty()) return;
        if (client.world == null) return;
        try {
            RegistryOps<NbtElement> ops = client.world.getRegistryManager().getOps(NbtOps.INSTANCE);
            var result = ItemStack.CODEC.encodeStart(ops, stack);
            result.result().ifPresent(el -> {
                if (el instanceof NbtCompound c) {
                    client.keyboard.setClipboard(c.toString());
                    if (client.player != null) {
                        client.player.sendMessage(Text.literal("§a✔ NBT скопирован в буфер!"), true);
                    }
                }
            });
        } catch (Exception ignored) {}
    }
}
