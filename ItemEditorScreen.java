package net.custom.itemeditor.gui;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.DataResult;
import net.custom.itemeditor.ItemEditorClient;
import net.custom.itemeditor.util.GradientUtils;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.InputUtil;
import net.minecraft.component.ComponentType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.*;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryOps;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;
import net.minecraft.util.Unit;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.Merchant;
import net.minecraft.village.TradeOffer;
import net.minecraft.village.TradeOfferList;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.util.*;

public class ItemEditorScreen extends Screen {
    private final MinecraftClient client;
    private final ItemStack initialStack;
    private ItemStack previewStack;

    private final Deque<ItemStack> undoHistory = new ArrayDeque<>();
    private final Deque<ItemStack> redoHistory = new ArrayDeque<>();
    private static final int MAX_HISTORY = 15;

    private static class Particle {
        float x, y, vx, vy;
        int color;
        float life, maxLife;
        float size;

        Particle(int startX, int startY, int endX, int endY, int color) {
            this.x = startX + (float)Math.random() * (endX - startX);
            this.y = startY + (float)Math.random() * (endY - startY);
            this.vx = ((float)Math.random() - 0.5f) * 0.8f;
            this.vy = -(0.3f + (float)Math.random() * 0.7f);
            this.color = color;
            this.maxLife = 60 + (float)Math.random() * 40;
            this.life = maxLife;
            this.size = 1.0f + (float)Math.random() * 2.0f;
        }

        void update() { x += vx; y += vy; vy -= 0.01f; life -= 1.0f; }
        boolean isAlive() { return life > 0; }
        int getAlpha() { return Math.max(0, Math.min(255, (int)(life / maxLife * 180))); }
    }

    private final List<Particle> particles = new ArrayList<>();
    private long lastParticleSpawn = 0;

    public enum GuiTheme {
        SLATE("§bSlate Dark", 0xFF16161B, 0xFF1D1D24, 0xFF2D2D38, 0xFF00D2FF, 0xFF00E5FF),
        OBSIDIAN("§5Obsidian", 0xFF120E17, 0xFF1A1422, 0xFF352646, 0xFFB5179E, 0xFFE056FD),
        NETHER("§cNether", 0xFF180D0D, 0xFF241313, 0xFF452020, 0xFFFF3838, 0xFFFF5E57),
        MATRIX("§aTerminal", 0xFF0A140D, 0xFF0F1E14, 0xFF1C3825, 0xFF00FF66, 0xFF2ED573),
        GOLD("§6Royal Gold", 0xFF16140C, 0xFF221F13, 0xFF443D24, 0xFFFFC048, 0xFFFFA801);

        public final String title;
        public final int bgCard, bgInner, border, accent, glow;

        GuiTheme(String title, int bgCard, int bgEnd, int border, int accent, int glow) {
            this.title = title; this.bgCard = bgCard; this.bgInner = bgEnd;
            this.border = border; this.accent = accent; this.glow = glow;
        }
    }

    private static GuiTheme currentTheme = GuiTheme.SLATE;
    private enum Tab { GENERAL, ATTRIBUTES, ENCHANTMENTS, POTIONS, LORE, UTILS, NBT, PRESETS, EXTRA }
    private Tab currentTab = Tab.GENERAL;

    private final List<ClickableWidget> generalWidgets = new ArrayList<>();
    private final List<ClickableWidget> attributeWidgets = new ArrayList<>();
    private final List<ClickableWidget> enchantmentWidgets = new ArrayList<>();
    private final List<ClickableWidget> enchGridWidgets = new ArrayList<>();
    private final List<ClickableWidget> activeEnchWidgets = new ArrayList<>();
    private final List<ClickableWidget> potionWidgets = new ArrayList<>();
    private final List<ClickableWidget> activePotionWidgets = new ArrayList<>();
    private final List<ClickableWidget> loreWidgets = new ArrayList<>();
    private final List<ClickableWidget> utilWidgets = new ArrayList<>();
    private final List<ClickableWidget> nbtWidgets = new ArrayList<>();
    private final List<ClickableWidget> presetWidgets = new ArrayList<>();
    private final List<ClickableWidget> extraWidgets = new ArrayList<>();

    private TextFieldWidget nameField, modelDataField;
    private boolean isUnbreakable = false, hideFlags = false, forceGlint = false;
    private ButtonWidget unbreakableBtn, hideFlagsBtn, glintBtn, rarityBtn;
    private int currentRarityIdx = 0;
    private static final Rarity[] RARITIES = { Rarity.COMMON, Rarity.UNCOMMON, Rarity.RARE, Rarity.EPIC };
    private static final String[] RARITY_NAMES = { "§fОбычный", "§eНеобычный", "§bРедкий", "§dЭпический" };

    private boolean isPercentageMode = true;
    private ButtonWidget modeToggleBtn;
    private TextFieldWidget damageField, attackSpeedField, healthField, speedField, armorField, toughnessField;
    private TextFieldWidget knockbackField, reachField, blockReachField, scaleField, stepHeightField, knockbackResField;

    private TextFieldWidget enchSearchField, enchLevelInput;
    private final List<RegistryEntry<Enchantment>> allEnchantments = new ArrayList<>();
    private final List<RegistryEntry<Enchantment>> filteredEnchantments = new ArrayList<>();
    private final Map<RegistryEntry<Enchantment>, Integer> pendingEnchantments = new LinkedHashMap<>();
    private int enchPage = 0;
    private static final int ENCH_GRID_COLS = 4;
    private static final int ENCH_GRID_ROWS = 3;
    private ButtonWidget enchPrevBtn, enchNextBtn;

    private final List<RegistryEntry<StatusEffect>> allEffects = new ArrayList<>();
    private int currentEffectIndex = 0;
    private ButtonWidget effectSelectBtn;
    private TextFieldWidget effectAmpField, effectDurationField, potionColorField;
    private boolean isPotionInfinite = true;
    private ButtonWidget infiniteToggleBtn;
    private final List<StatusEffectInstance> customPotionEffects = new ArrayList<>();

    private final List<String> loreLines = new ArrayList<>();
    private int lorePage = 0;
    private final TextFieldWidget[] loreFields = new TextFieldWidget[5];
    private ButtonWidget lorePagePrevBtn, lorePageNextBtn;
    private int activeLoreFieldIndex = 0;

    private TextFieldWidget headNameField, hexColorField;
    private int forcedCount;

    private TextFieldWidget nbtCodeField;
    private boolean isNbtDirty = false;
    private boolean updatingNbtField = false;

    private TextFieldWidget presetNameField;
    private final List<String> savedPresets = new ArrayList<>();
    private int currentPresetIndex = 0;
    private ButtonWidget presetSelectBtn;
    private ButtonWidget themeBtn;

    private TextFieldWidget internalNameField, maxDamageField, cooldownField, enchantLevelField;
    private TextFieldWidget repairableField, containerItemField;
    private ButtonWidget storedEnchBtn, equippableBtn, glintExtraBtn;
    private boolean applyStoredEnchantments = false;
    private int equippableSlotIdx = 0;
    private static final EquipmentSlot[] EQUIPPABLE_SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND };
    private static final String[] EQUIPPABLE_NAMES = { "Шлем", "Нагрудь", "Ноги", "Ботинки", "Рука" };

    private String initName = "";
    private String initModelData = "";
    private String initDamage = "0", initAttackSpeed = "0", initHealth = "0", initSpeed = "0", initArmor = "0", initToughness = "0";
    private String initKnockback = "0", initReach = "0", initBlockReach = "0", initScale = "0", initStepHeight = "0", initKnockbackRes = "0";
    private String initPotionColor = "";
    private String initInternalName = "", initMaxDamage = "", initCooldown = "", initEnchantable = "";
    private String initRepairable = "";

    // Увеличенный размер окна
    public static final int W = 500;
    public static final int H = 272;

    public ItemEditorScreen(ItemStack stack) {
        super(Text.literal("Infinity Item Editor v2"));
        this.client = MinecraftClient.getInstance();
        this.previewStack = (stack == null || stack.isEmpty()) ? new ItemStack(net.minecraft.item.Items.DIAMOND_SWORD) : stack.copy();
        this.initialStack = this.previewStack.copy();
        this.forcedCount = this.previewStack.getCount();
        readMemoryFromStack(this.previewStack);
    }

    private void readMemoryFromStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        Text customName = stack.get(DataComponentTypes.CUSTOM_NAME);
        initName = (customName != null) ? customName.getString().replace('§', '&') : "";
        Text itemName = stack.get(DataComponentTypes.ITEM_NAME);
        initInternalName = (itemName != null) ? itemName.getString() : "";
        Integer maxDmg = stack.get(DataComponentTypes.MAX_DAMAGE);
        initMaxDamage = (maxDmg != null) ? String.valueOf(maxDmg) : "";

        loreLines.clear();
        LoreComponent loreComp = stack.get(DataComponentTypes.LORE);
        if (loreComp != null) {
            for (Text line : loreComp.lines()) loreLines.add(line.getString().replace('§', '&'));
        }
        while (loreLines.size() < 5) loreLines.add("");

        pendingEnchantments.clear();
        applyStoredEnchantments = false;
        ItemEnchantmentsComponent enchs = stack.get(DataComponentTypes.ENCHANTMENTS);
        if (enchs != null && !enchs.isEmpty()) {
            for (RegistryEntry<Enchantment> ench : enchs.getEnchantments()) {
                pendingEnchantments.put(ench, enchs.getLevel(ench));
            }
        }
        ItemEnchantmentsComponent storedEnchs = stack.get(DataComponentTypes.STORED_ENCHANTMENTS);
        if (storedEnchs != null && !storedEnchs.isEmpty() && pendingEnchantments.isEmpty()) {
            for (RegistryEntry<Enchantment> ench : storedEnchs.getEnchantments()) {
                pendingEnchantments.put(ench, storedEnchs.getLevel(ench));
            }
            applyStoredEnchantments = true;
        }

        isUnbreakable = stack.contains(DataComponentTypes.UNBREAKABLE);
        forceGlint = Boolean.TRUE.equals(stack.get(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE));
        hideFlags = readHideFlags(stack);

        Rarity r = stack.getOrDefault(DataComponentTypes.RARITY, Rarity.COMMON);
        for (int i = 0; i < RARITIES.length; i++) if (RARITIES[i] == r) { currentRarityIdx = i; break; }

        CustomModelDataComponent cmdComp = stack.get(DataComponentTypes.CUSTOM_MODEL_DATA);
        initModelData = (cmdComp != null && !cmdComp.floats().isEmpty()) ? String.valueOf((int)(float)cmdComp.floats().get(0)) : "";

        initDamage = "0"; initAttackSpeed = "0"; initHealth = "0"; initSpeed = "0";
        initArmor = "0"; initToughness = "0"; initKnockback = "0"; initReach = "0";
        initBlockReach = "0"; initScale = "0"; initStepHeight = "0"; initKnockbackRes = "0";

        AttributeModifiersComponent attrs = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (attrs != null && client.world != null) {
            DynamicRegistryManager regMan = client.world.getRegistryManager();
            var attrRegistry = regMan.getOrThrow(RegistryKeys.ATTRIBUTE);
            for (var entry : attrs.modifiers()) {
                double val = entry.modifier().value();
                boolean isPerc = entry.modifier().operation() == EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
                if (isPerc) { isPercentageMode = true; val = Math.round(val * 100.0); }
                String valStr = String.valueOf((long) val);
                Identifier attrId = attrRegistry.getId(entry.attribute().value());
                if (attrId == null) continue;
                String path = attrId.getPath();
                if (path.endsWith("attack_damage")) initDamage = valStr;
                else if (path.endsWith("attack_speed")) initAttackSpeed = valStr;
                else if (path.endsWith("max_health")) initHealth = valStr;
                else if (path.endsWith("movement_speed")) initSpeed = valStr;
                else if (path.endsWith("armor")) initArmor = valStr;
                else if (path.endsWith("armor_toughness")) initToughness = valStr;
                else if (path.endsWith("attack_knockback")) initKnockback = valStr;
                else if (path.endsWith("entity_interaction_range")) initReach = valStr;
                else if (path.endsWith("block_interaction_range")) initBlockReach = valStr;
                else if (path.endsWith("scale")) initScale = valStr;
                else if (path.endsWith("step_height")) initStepHeight = valStr;
                else if (path.endsWith("knockback_resistance")) initKnockbackRes = valStr;
            }
        }

        customPotionEffects.clear();
        PotionContentsComponent potion = stack.get(DataComponentTypes.POTION_CONTENTS);
        initPotionColor = "";
        if (potion != null) {
            for (StatusEffectInstance inst : potion.customEffects()) customPotionEffects.add(inst);
            if (potion.customColor().isPresent()) initPotionColor = String.format("#%06X", potion.customColor().get());
        }

        initCooldown = readCooldown(stack);
        initEnchantable = readEnchantable(stack);
        initRepairable = readRepairable(stack);
        readEquippableSlot(stack);
    }

    private void pushUndo() {
        ItemStack current = buildEditedStack().copy();
        if (undoHistory.size() >= MAX_HISTORY) undoHistory.removeLast();
        undoHistory.push(current);
        redoHistory.clear();
    }

    private void performUndo() {
        if (undoHistory.isEmpty()) return;
        redoHistory.push(buildEditedStack().copy());
        ItemStack prev = undoHistory.pop();
        this.previewStack = prev.copy();
        this.forcedCount = prev.getCount();
        readMemoryFromStack(prev);
        this.init();
    }

    private void performRedo() {
        if (redoHistory.isEmpty()) return;
        undoHistory.push(buildEditedStack().copy());
        ItemStack next = redoHistory.pop();
        this.previewStack = next.copy();
        this.forcedCount = next.getCount();
        readMemoryFromStack(next);
        this.init();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private String readCooldown(ItemStack stack) {
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getName().toUpperCase(Locale.ROOT).contains("USE_COOLDOWN")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType cType) {
                        Object val = stack.get(cType);
                        if (val != null) {
                            try {
                                Method m = val.getClass().getMethod("seconds");
                                Object s = m.invoke(val);
                                if (s instanceof Float fl) return String.valueOf(fl);
                            } catch (Throwable ignored) {}
                        }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private String readEnchantable(ItemStack stack) {
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getName().toUpperCase(Locale.ROOT).contains("ENCHANTABLE")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType cType) {
                        Object val = stack.get(cType);
                        if (val != null) {
                            try {
                                Method m = val.getClass().getMethod("value");
                                Object v = m.invoke(val);
                                if (v instanceof Integer i) return String.valueOf(i);
                            } catch (Throwable ignored) {}
                            try {
                                Method m = val.getClass().getMethod("maxLevel");
                                Object v = m.invoke(val);
                                if (v instanceof Integer i) return String.valueOf(i);
                            } catch (Throwable ignored) {}
                        }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private String readRepairable(ItemStack stack) {
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getName().equalsIgnoreCase("REPAIRABLE")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType cType) {
                        Object val = stack.get(cType);
                        if (val != null) {
                            try {
                                Method m = val.getClass().getMethod("items");
                                Object itemsObj = m.invoke(val);
                                if (itemsObj instanceof Iterable<?> it) {
                                    for (Object entry : it) {
                                        if (entry instanceof RegistryEntry<?> re && re.value() instanceof Item i) {
                                            return Registries.ITEM.getId(i).getPath();
                                        }
                                    }
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void readEquippableSlot(ItemStack stack) {
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getName().equalsIgnoreCase("EQUIPPABLE")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType cType) {
                        Object val = stack.get(cType);
                        if (val != null) {
                            try {
                                Method m = val.getClass().getMethod("slot");
                                Object slotObj = m.invoke(val);
                                if (slotObj instanceof EquipmentSlot es) {
                                    for (int i = 0; i < EQUIPPABLE_SLOTS.length; i++) {
                                        if (EQUIPPABLE_SLOTS[i] == es) { equippableSlotIdx = i; break; }
                                    }
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void applyUseCooldown(ItemStack stack, float seconds) {
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getName().toUpperCase(Locale.ROOT).contains("USE_COOLDOWN")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType cType) {
                        if (seconds <= 0) { stack.remove(cType); return; }
                        Class<?> uccClass = Class.forName("net.minecraft.component.type.UseCooldownComponent");
                        Object instance = null;
                        for (Constructor<?> ctor : uccClass.getDeclaredConstructors()) {
                            Class<?>[] pt = ctor.getParameterTypes();
                            ctor.setAccessible(true);
                            if (pt.length == 1 && (pt[0] == float.class || pt[0] == Float.class)) {
                                instance = ctor.newInstance(seconds); break;
                            } else if (pt.length == 2 && (pt[0] == float.class || pt[0] == Float.class) && pt[1] == Optional.class) {
                                instance = ctor.newInstance(seconds, Optional.empty()); break;
                            }
                        }
                        if (instance != null) stack.set(cType, instance);
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void applyEnchantable(ItemStack stack, int level) {
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getName().toUpperCase(Locale.ROOT).contains("ENCHANTABLE")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType cType) {
                        if (level <= 0) { stack.remove(cType); return; }
                        Class<?> ecClass = Class.forName("net.minecraft.component.type.EnchantableComponent");
                        Object instance = null;
                        for (Constructor<?> ctor : ecClass.getDeclaredConstructors()) {
                            Class<?>[] pt = ctor.getParameterTypes();
                            ctor.setAccessible(true);
                            if (pt.length == 1 && (pt[0] == int.class || pt[0] == Integer.class)) {
                                instance = ctor.newInstance(level); break;
                            }
                        }
                        if (instance != null) stack.set(cType, instance);
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private boolean applyRepairable(ItemStack stack, String idRaw) {
        try {
            ComponentType repairableType = null;
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getName().equalsIgnoreCase("REPAIRABLE")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType ct2) repairableType = ct2;
                    break;
                }
            }
            if (repairableType == null) return false;
            if (idRaw == null || idRaw.trim().isEmpty()) { stack.remove(repairableType); return true; }

            Identifier id = Identifier.tryParse(idRaw.contains(":") ? idRaw.trim() : "minecraft:" + idRaw.trim());
            if (id == null) return false;
            Item item = Registries.ITEM.get(id);
            if (item == null) return false;

            Class<?> rcClass = Class.forName("net.minecraft.component.type.RepairableComponent");
            Object itemEntry = null;
            for (Method m : Registries.ITEM.getClass().getMethods()) {
                if (m.getName().equals("getEntry") && m.getParameterCount() == 1 && m.getParameterTypes()[0] == Item.class) {
                    try {
                        Object res = m.invoke(Registries.ITEM, item);
                        if (res instanceof Optional<?> opt && opt.isPresent()) { itemEntry = opt.get(); break; }
                        if (res instanceof RegistryEntry<?> re) { itemEntry = re; break; }
                    } catch (Throwable ignored) {}
                }
            }

            Object instance = null;
            if (itemEntry != null) {
                Class<?> relClass = Class.forName("net.minecraft.registry.entry.RegistryEntryList");
                for (Method m : relClass.getMethods()) {
                    if (Modifier.isStatic(m.getModifiers()) && m.getName().equals("of")) {
                        try { instance = m.invoke(null, itemEntry); if (instance != null) break; } catch (Throwable ignored) {}
                    }
                }
            }
            if (instance == null) {
                for (Constructor<?> ctor : rcClass.getDeclaredConstructors()) {
                    Class<?>[] pt = ctor.getParameterTypes();
                    ctor.setAccessible(true);
                    if (pt.length == 1 && Collection.class.isAssignableFrom(pt[0]) && itemEntry != null) {
                        instance = ctor.newInstance(List.of(itemEntry)); break;
                    }
                }
            }
            if (instance != null) { stack.set(repairableType, instance); return true; }
        } catch (Throwable ignored) {}
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private boolean applyEquippable(ItemStack stack, EquipmentSlot slot) {
        try {
            ComponentType equippableType = null;
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getName().equalsIgnoreCase("EQUIPPABLE")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType ct2) equippableType = ct2;
                    break;
                }
            }
            if (equippableType == null) return false;
            Class<?> ecClass = Class.forName("net.minecraft.component.type.EquippableComponent");
            Object builderObj = null;
            for (Method m : ecClass.getMethods()) {
                if (Modifier.isStatic(m.getModifiers()) && m.getName().equals("builder") && m.getParameterCount() == 1) {
                    try { builderObj = m.invoke(null, slot); if (builderObj != null) break; } catch (Throwable ignored) {}
                }
            }
            if (builderObj == null) return false;
            Object instance = null;
            for (Method m : builderObj.getClass().getMethods()) {
                if (m.getName().equals("build") && m.getParameterCount() == 0) { instance = m.invoke(builderObj); break; }
            }
            if (instance != null) { stack.set(equippableType, instance); return true; }
        } catch (Throwable ignored) {}
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private boolean addToContainer(ItemStack stack, String idRaw) {
        try {
            ComponentType containerType = null;
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getName().equalsIgnoreCase("CONTAINER")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType ct2) containerType = ct2;
                    break;
                }
            }
            if (containerType == null) return false;
            Identifier id = Identifier.tryParse(idRaw.contains(":") ? idRaw.trim() : "minecraft:" + idRaw.trim());
            if (id == null) return false;
            Item item = Registries.ITEM.get(id);
            if (item == null) return false;

            List<ItemStack> list = new ArrayList<>();
            Object existing = stack.get(containerType);
            if (existing != null) {
                try {
                    Method streamM = existing.getClass().getMethod("stream");
                    Object streamObj = streamM.invoke(existing);
                    if (streamObj instanceof java.util.stream.Stream<?> st) {
                        st.forEach(o -> { if (o instanceof ItemStack is && !is.isEmpty()) list.add(is.copy()); });
                    }
                } catch (Throwable ignored) {}
            }
            if (list.size() >= 27) return false;
            list.add(new ItemStack(item, 1));

            Class<?> iccClass = Class.forName("net.minecraft.component.type.ItemContainerContents");
            Object instance = null;
            for (Method m : iccClass.getMethods()) {
                if (Modifier.isStatic(m.getModifiers()) && m.getName().equals("fromItems") && m.getParameterCount() == 1) {
                    try { instance = m.invoke(null, list); if (instance != null) break; } catch (Throwable ignored) {}
                }
            }
            if (instance != null) { stack.set(containerType, instance); return true; }
        } catch (Throwable ignored) {}
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private boolean clearContainer(ItemStack stack) {
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getName().equalsIgnoreCase("CONTAINER")) {
                    f.setAccessible(true);
                    Object ct = f.get(null);
                    if (ct instanceof ComponentType cType) { stack.remove(cType); return true; }
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private boolean readHideFlags(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                String name = f.getName().toUpperCase(Locale.ROOT);
                if (name.contains("HIDE_ADDITIONAL_TOOLTIP") || name.contains("HIDE_TOOLTIP")) {
                    f.setAccessible(true);
                    Object ctObj = f.get(null);
                    if (ctObj instanceof ComponentType ct) {
                        Object val = stack.get(ct);
                        if (val != null) {
                            if (val instanceof Boolean b) return b;
                            return true;
                        }
                    }
                } else if (name.contains("TOOLTIP_DISPLAY")) {
                    f.setAccessible(true);
                    Object ctObj = f.get(null);
                    if (ctObj instanceof ComponentType ct) {
                        Object val = stack.get(ct);
                        if (val != null) {
                            try {
                                Method m1 = val.getClass().getMethod("hideTooltip");
                                if (Boolean.TRUE.equals(m1.invoke(val))) return true;
                            } catch (Throwable ignored) {}
                            try {
                                Method m2 = val.getClass().getMethod("hiddenComponents");
                                Object comps = m2.invoke(val);
                                if (comps instanceof Collection<?> c && !c.isEmpty()) return true;
                            } catch (Throwable ignored) {}
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void applyHideFlags(ItemStack stack, boolean hide) {
        if (stack == null || stack.isEmpty()) return;
        if (!hide) {
            try {
                for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers())) continue;
                    String name = f.getName().toUpperCase(Locale.ROOT);
                    if (name.contains("HIDE_ADDITIONAL_TOOLTIP") || name.contains("HIDE_TOOLTIP") || name.contains("TOOLTIP_DISPLAY")) {
                        f.setAccessible(true);
                        Object ctObj = f.get(null);
                        if (ctObj instanceof ComponentType ct) stack.remove(ct);
                    }
                }
            } catch (Throwable ignored) {}
            return;
        }
        boolean applied = false;
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getName().toUpperCase(Locale.ROOT).contains("HIDE_ADDITIONAL_TOOLTIP")) {
                    f.setAccessible(true);
                    Object ctObj = f.get(null);
                    if (ctObj instanceof ComponentType ct) { stack.set(ct, Unit.INSTANCE); applied = true; break; }
                }
            }
        } catch (Throwable ignored) {}
        if (applied) return;
        try {
            for (Field f : DataComponentTypes.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getName().toUpperCase(Locale.ROOT).contains("TOOLTIP_DISPLAY")) {
                    f.setAccessible(true);
                    Object ctObj = f.get(null);
                    if (ctObj instanceof ComponentType ct) {
                        Class<?> tdcClass = Class.forName("net.minecraft.component.type.TooltipDisplayComponent");
                        List<ComponentType<?>> toHide = new ArrayList<>();
                        for (Field f2 : DataComponentTypes.class.getDeclaredFields()) {
                            if (!Modifier.isStatic(f2.getModifiers())) continue;
                            String n2 = f2.getName().toUpperCase(Locale.ROOT);
                            if (n2.equals("ENCHANTMENTS") || n2.equals("ATTRIBUTE_MODIFIERS") || n2.equals("UNBREAKABLE")
                                    || n2.equals("DYED_COLOR") || n2.equals("POTION_CONTENTS") || n2.equals("STORED_ENCHANTMENTS")
                                    || n2.equals("FIREWORKS") || n2.equals("PROFILE") || n2.equals("CONTAINER")
                                    || n2.equals("BANNER_PATTERNS") || n2.equals("MAP_ID") || n2.equals("MAP_COLOR")) {
                                f2.setAccessible(true);
                                Object c2 = f2.get(null);
                                if (c2 instanceof ComponentType ct2) toHide.add(ct2);
                            }
                        }
                        Object instance = null;
                        for (Constructor<?> ctor : tdcClass.getDeclaredConstructors()) {
                            Class<?>[] pt = ctor.getParameterTypes();
                            ctor.setAccessible(true);
                            if (pt.length == 2 && (pt[0] == boolean.class || pt[0] == Boolean.class)) {
                                if (Set.class.isAssignableFrom(pt[1])) { instance = ctor.newInstance(false, new LinkedHashSet<>(toHide)); break; }
                                else if (List.class.isAssignableFrom(pt[1])) { instance = ctor.newInstance(false, new ArrayList<>(toHide)); break; }
                            }
                        }
                        if (instance == null) {
                            for (Constructor<?> ctor : tdcClass.getDeclaredConstructors()) {
                                Class<?>[] pt = ctor.getParameterTypes();
                                ctor.setAccessible(true);
                                if (pt.length == 1 && (pt[0] == boolean.class || pt[0] == Boolean.class)) { instance = ctor.newInstance(true); break; }
                            }
                        }
                        if (instance != null) { stack.set(ct, instance); break; }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    private void loadRegistries() {
        if (client == null || client.world == null) return;
        allEnchantments.clear();
        allEffects.clear();
        var enchReg = client.world.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT);
        enchReg.streamEntries().forEach(allEnchantments::add);
        var effReg = client.world.getRegistryManager().getOrThrow(RegistryKeys.STATUS_EFFECT);
        effReg.streamEntries().forEach(allEffects::add);
    }

    private ItemStack decodeStack(NbtCompound nbt) {
        if (client == null || client.world == null) return ItemStack.EMPTY;
        RegistryOps<NbtElement> ops = client.world.getRegistryManager().getOps(NbtOps.INSTANCE);
        return ItemStack.CODEC.parse(ops, nbt).result().orElse(ItemStack.EMPTY);
    }

    private NbtCompound encodeStack(ItemStack stack) {
        if (client == null || client.world == null) return new NbtCompound();
        RegistryOps<NbtElement> ops = client.world.getRegistryManager().getOps(NbtOps.INSTANCE);
        DataResult<NbtElement> result = ItemStack.CODEC.encodeStart(ops, stack);
        NbtElement el = result.result().orElse(null);
        if (el instanceof NbtCompound c) return c;
        return new NbtCompound();
    }

    private void setPlayerHeadProfile(ItemStack stack, String name) {
        try {
            GameProfile gp = new GameProfile(UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes()), name);
            for (Method m : ProfileComponent.class.getMethods()) {
                if (Modifier.isStatic(m.getModifiers())
                        && ProfileComponent.class.isAssignableFrom(m.getReturnType())
                        && m.getParameterCount() == 1) {
                    Class<?> pt = m.getParameterTypes()[0];
                    if (pt == String.class) { stack.set(DataComponentTypes.PROFILE, (ProfileComponent) m.invoke(null, name)); return; }
                    else if (pt == Optional.class) { stack.set(DataComponentTypes.PROFILE, (ProfileComponent) m.invoke(null, Optional.of(name))); return; }
                    else if (pt == GameProfile.class) { stack.set(DataComponentTypes.PROFILE, (ProfileComponent) m.invoke(null, gp)); return; }
                }
            }
            List<Class<?>> candidates = new ArrayList<>(Arrays.asList(ProfileComponent.class.getDeclaredClasses()));
            try {
                Class<?>[] permitted = ProfileComponent.class.getPermittedSubclasses();
                if (permitted != null) candidates.addAll(Arrays.asList(permitted));
            } catch (Throwable ignored) {}
            for (Class<?> cls : candidates) {
                if (cls == null || !ProfileComponent.class.isAssignableFrom(cls) || Modifier.isAbstract(cls.getModifiers())) continue;
                for (Constructor<?> ctor : cls.getDeclaredConstructors()) {
                    Class<?>[] pt = ctor.getParameterTypes();
                    ctor.setAccessible(true);
                    if (pt.length == 1) {
                        if (pt[0] == GameProfile.class) { stack.set(DataComponentTypes.PROFILE, (ProfileComponent) ctor.newInstance(gp)); return; }
                        else if (pt[0] == String.class) { stack.set(DataComponentTypes.PROFILE, (ProfileComponent) ctor.newInstance(name)); return; }
                        else if (pt[0] == Optional.class) { stack.set(DataComponentTypes.PROFILE, (ProfileComponent) ctor.newInstance(Optional.of(name))); return; }
                    } else if (pt.length == 2 && pt[0] == Optional.class && pt[1] == Optional.class) {
                        stack.set(DataComponentTypes.PROFILE, (ProfileComponent) ctor.newInstance(Optional.of(name), Optional.empty())); return;
                    } else if (pt.length == 3 && pt[0] == Optional.class && pt[1] == Optional.class) {
                        stack.set(DataComponentTypes.PROFILE, (ProfileComponent) ctor.newInstance(Optional.of(name), Optional.empty(), com.mojang.authlib.properties.PropertyMap.EMPTY)); return;
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private int getTargetLoreIndex() {
        for (int i = 0; i < 5; i++) {
            if (loreFields[i] != null && loreFields[i].isFocused()) return i;
        }
        return Math.max(0, Math.min(4, activeLoreFieldIndex));
    }

    @Override
    protected void init() {
        int startX = (this.width - W) / 2;
        int startY = (this.height - H) / 2;

        this.clearChildren();
        clearAllWidgets();

        int tabY = startY + 22;
        int tabStartX = startX + 8;

        // 9 вкладок увеличенной ширины
        addDrawableChild(ButtonWidget.builder(Text.literal("Общее"), b -> setTab(Tab.GENERAL)).dimensions(tabStartX, tabY, 48, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Бой"), b -> setTab(Tab.ATTRIBUTES)).dimensions(tabStartX + 50, tabY, 42, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Чары"), b -> setTab(Tab.ENCHANTMENTS)).dimensions(tabStartX + 94, tabY, 44, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Зелья"), b -> setTab(Tab.POTIONS)).dimensions(tabStartX + 140, tabY, 44, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Lore"), b -> setTab(Tab.LORE)).dimensions(tabStartX + 186, tabY, 42, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Утилиты"), b -> setTab(Tab.UTILS)).dimensions(tabStartX + 230, tabY, 54, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("§eКод"), b -> setTab(Tab.NBT)).dimensions(tabStartX + 286, tabY, 42, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Пресеты"), b -> setTab(Tab.PRESETS)).dimensions(tabStartX + 330, tabY, 54, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("§d★ Доп"), b -> setTab(Tab.EXTRA)).dimensions(tabStartX + 386, tabY, 48, 18).build());

        this.themeBtn = ButtonWidget.builder(Text.literal("🎨 " + currentTheme.title), b -> {
            currentTheme = GuiTheme.values()[(currentTheme.ordinal() + 1) % GuiTheme.values().length];
            b.setMessage(Text.literal("🎨 " + currentTheme.title));
        }).dimensions(startX + W - 86, startY + 4, 80, 15).build();
        this.addDrawableChild(this.themeBtn);

        // Координаты внутри левой карточки (338px шириной)
        int leftX = startX + 16;
        int contentY = startY + 54;
        int fullW = 322;

        // ==========================================
        // 1. GENERAL
        // ==========================================
        this.nameField = new TextFieldWidget(this.textRenderer, leftX, contentY + 2, 212, 16, Text.literal(""));
        this.nameField.setMaxLength(4096);
        this.nameField.setText(initName);
        this.nameField.setChangedListener(s -> this.initName = s);
        addGeneral(this.nameField);

        addGeneral(ButtonWidget.builder(Text.literal("§d🌈"), b -> {
            pushUndo();
            generateRainbowName();
        }).dimensions(leftX + 214, contentY + 2, 28, 16).build());

        addGeneral(ButtonWidget.builder(Text.literal("§bГрадиент"), b -> {
            String currentText = this.nameField.getText();
            if (currentText.isEmpty()) currentText = "Предмет";
            this.initName = currentText;
            if (this.client != null) {
                this.client.setScreen(new GradientDialogScreen(this, currentText, previewStack, res -> {
                    pushUndo();
                    this.initName = res;
                    if (this.nameField != null) this.nameField.setText(res);
                }));
            }
        }).dimensions(leftX + 244, contentY + 2, 78, 16).build());

        String[] colors = {"&c", "&6", "&e", "&a", "&b", "&d", "&f", "&l"};
        String[] colorNames = {"§c█", "§6█", "§e█", "§a█", "§b█", "§d█", "§f█", "§lB"};
        for (int i = 0; i < colors.length; i++) {
            final String code = colors[i];
            addGeneral(ButtonWidget.builder(Text.literal(colorNames[i]), b -> {
                this.nameField.setText(this.nameField.getText() + code);
                this.initName = this.nameField.getText();
            }).dimensions(leftX + (i * 40), contentY + 22, 38, 14).build());
        }

        this.modelDataField = new TextFieldWidget(this.textRenderer, leftX, contentY + 42, 158, 16, Text.literal(""));
        this.modelDataField.setPlaceholder(Text.literal("CustomModelData"));
        this.modelDataField.setText(initModelData);
        addGeneral(this.modelDataField);

        this.rarityBtn = ButtonWidget.builder(Text.literal("Редкость: " + RARITY_NAMES[currentRarityIdx]), b -> {
            currentRarityIdx = (currentRarityIdx + 1) % RARITIES.length;
            previewStack.set(DataComponentTypes.RARITY, RARITIES[currentRarityIdx]);
            b.setMessage(Text.literal("Редкость: " + RARITY_NAMES[currentRarityIdx]));
        }).dimensions(leftX + 162, contentY + 42, 160, 16).build();
        this.rarityBtn.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Клик — сменить редкость предмета")));
        addGeneral(this.rarityBtn);

        this.unbreakableBtn = ButtonWidget.builder(getUnbreakableText(), b -> { this.isUnbreakable = !this.isUnbreakable; b.setMessage(getUnbreakableText()); }).dimensions(leftX, contentY + 62, 158, 16).build();
        this.unbreakableBtn.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Сделать предмет нерушимым")));
        addGeneral(this.unbreakableBtn);

        this.glintBtn = ButtonWidget.builder(getGlintText(), b -> {
            this.forceGlint = !this.forceGlint;
            b.setMessage(getGlintText());
            if (glintExtraBtn != null) glintExtraBtn.setMessage(getGlintText());
        }).dimensions(leftX + 164, contentY + 62, 158, 16).build();
        this.glintBtn.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Принудительное засвечивание")));
        addGeneral(this.glintBtn);

        this.hideFlagsBtn = ButtonWidget.builder(getHideFlagsText(), b -> { this.hideFlags = !this.hideFlags; b.setMessage(getHideFlagsText()); }).dimensions(leftX, contentY + 82, 158, 16).build();
        this.hideFlagsBtn.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Скрыть дополнительную информацию в тултипе")));
        addGeneral(this.hideFlagsBtn);

        addGeneral(ButtonWidget.builder(Text.literal("§a🔧 Починить"), b -> { previewStack.set(DataComponentTypes.DAMAGE, 0); b.setMessage(Text.literal("§a✔ 100%")); }).dimensions(leftX + 164, contentY + 82, 158, 16).build());

        addGeneral(ButtonWidget.builder(Text.literal("§8🧹 Очистить NBT"), b -> {
            pushUndo();
            this.previewStack = new ItemStack(this.previewStack.getItem(), this.forcedCount);
            readMemoryFromStack(this.previewStack);
            this.init();
        }).dimensions(leftX, contentY + 104, fullW, 17).build());

        addGeneral(ButtonWidget.builder(Text.literal("§e📝 Перейти в Lore >>"), b -> setTab(Tab.LORE)).dimensions(leftX, contentY + 124, fullW, 17).build());

        addGeneral(ButtonWidget.builder(Text.literal("§b↺ Загрузить предмет из руки"), b -> {
            if (this.client != null && this.client.player != null) {
                pushUndo();
                this.previewStack = this.client.player.getMainHandStack().copy();
                this.forcedCount = this.previewStack.getCount();
                readMemoryFromStack(this.previewStack);
                this.init();
            }
        }).dimensions(leftX, contentY + 144, fullW, 17).build());

        int histY = contentY + 170;
        int hw = 78, hgap = 4;
        addGeneral(ButtonWidget.builder(Text.literal("§e↶ Отмена"), b -> performUndo()).dimensions(leftX, histY, hw, 16).build());
        addGeneral(ButtonWidget.builder(Text.literal("§e↷ Повтор"), b -> performRedo()).dimensions(leftX + (hw + hgap), histY, hw, 16).build());
        addGeneral(ButtonWidget.builder(Text.literal("§d🎲 Рандом"), b -> generateRandomArtifact()).dimensions(leftX + (hw + hgap) * 2, histY, hw + 4, 16).build());
        addGeneral(ButtonWidget.builder(Text.literal("§c↺ Сброс"), b -> {
            pushUndo();
            this.previewStack = this.initialStack.copy();
            this.forcedCount = this.previewStack.getCount();
            readMemoryFromStack(this.previewStack);
            this.init();
        }).dimensions(leftX + (hw + hgap) * 2 + hw + 8, histY, hw - 4, 16).build());

        // ==========================================
        // 2. ATTRIBUTES
        // ==========================================
        this.modeToggleBtn = ButtonWidget.builder(Text.literal(getModeBtnText()), b -> { this.isPercentageMode = !this.isPercentageMode; b.setMessage(Text.literal(getModeBtnText())); }).dimensions(leftX, contentY, fullW, 18).build();
        addAttribute(this.modeToggleBtn);

        int rowStartY = contentY + 24;
        int c1Label = leftX;
        int c1X = leftX + 112;
        int c2Label = leftX + 170;
        int c2X = leftX + 276;
        int fw = 46;

        this.damageField = new TextFieldWidget(this.textRenderer, c1X, rowStartY, fw, 13, Text.literal("0"));
        this.attackSpeedField = new TextFieldWidget(this.textRenderer, c1X, rowStartY + 16, fw, 13, Text.literal("0"));
        this.healthField = new TextFieldWidget(this.textRenderer, c1X, rowStartY + 32, fw, 13, Text.literal("0"));
        this.speedField = new TextFieldWidget(this.textRenderer, c1X, rowStartY + 48, fw, 13, Text.literal("0"));
        this.armorField = new TextFieldWidget(this.textRenderer, c1X, rowStartY + 64, fw, 13, Text.literal("0"));
        this.toughnessField = new TextFieldWidget(this.textRenderer, c1X, rowStartY + 80, fw, 13, Text.literal("0"));

        this.knockbackField = new TextFieldWidget(this.textRenderer, c2X, rowStartY, fw, 13, Text.literal("0"));
        this.reachField = new TextFieldWidget(this.textRenderer, c2X, rowStartY + 16, fw, 13, Text.literal("0"));
        this.blockReachField = new TextFieldWidget(this.textRenderer, c2X, rowStartY + 32, fw, 13, Text.literal("0"));
        this.scaleField = new TextFieldWidget(this.textRenderer, c2X, rowStartY + 48, fw, 13, Text.literal("0"));
        this.stepHeightField = new TextFieldWidget(this.textRenderer, c2X, rowStartY + 64, fw, 13, Text.literal("0"));
        this.knockbackResField = new TextFieldWidget(this.textRenderer, c2X, rowStartY + 80, fw, 13, Text.literal("0"));

        damageField.setText(initDamage); attackSpeedField.setText(initAttackSpeed); healthField.setText(initHealth);
        speedField.setText(initSpeed); armorField.setText(initArmor); toughnessField.setText(initToughness);
        knockbackField.setText(initKnockback); reachField.setText(initReach); blockReachField.setText(initBlockReach);
        scaleField.setText(initScale); stepHeightField.setText(initStepHeight); knockbackResField.setText(initKnockbackRes);

        addAttribute(damageField); addAttribute(attackSpeedField); addAttribute(healthField); addAttribute(speedField); addAttribute(armorField); addAttribute(toughnessField);
        addAttribute(knockbackField); addAttribute(reachField); addAttribute(blockReachField); addAttribute(scaleField); addAttribute(stepHeightField); addAttribute(knockbackResField);

        int presY = rowStartY + 104;
        int pw = 78, pgap = 3;
        addAttribute(ButtonWidget.builder(Text.literal("§4⚔ +5000%"), b -> { isPercentageMode=true; modeToggleBtn.setMessage(Text.literal(getModeBtnText())); damageField.setText("5000"); attackSpeedField.setText("1000"); reachField.setText("500"); knockbackField.setText("1000"); }).dimensions(leftX, presY, pw, 18).build());
        addAttribute(ButtonWidget.builder(Text.literal("§9🛡 +2000%"), b -> { isPercentageMode=true; modeToggleBtn.setMessage(Text.literal(getModeBtnText())); healthField.setText("2000"); armorField.setText("1000"); toughnessField.setText("500"); knockbackResField.setText("100"); stepHeightField.setText("200"); }).dimensions(leftX + (pw + pgap), presY, pw, 18).build());
        addAttribute(ButtonWidget.builder(Text.literal("§d巨人 +200%"), b -> { isPercentageMode=true; modeToggleBtn.setMessage(Text.literal(getModeBtnText())); scaleField.setText("200"); healthField.setText("1000"); reachField.setText("300"); damageField.setText("1000"); }).dimensions(leftX + (pw + pgap) * 2, presY, pw, 18).build());
        addAttribute(ButtonWidget.builder(Text.literal("§6★ БОГ"), b -> { isPercentageMode=true; modeToggleBtn.setMessage(Text.literal(getModeBtnText())); damageField.setText("5000"); attackSpeedField.setText("1000"); healthField.setText("5000"); speedField.setText("200"); armorField.setText("2000"); toughnessField.setText("1000"); knockbackField.setText("1000"); reachField.setText("1000"); scaleField.setText("150"); stepHeightField.setText("250"); knockbackResField.setText("100"); }).dimensions(leftX + (pw + pgap) * 3, presY, pw + 4, 18).build());

        // ==========================================
        // 3. ENCHANTMENTS
        // ==========================================
        loadRegistries();
        updateEnchantmentFilter("");
        this.enchSearchField = new TextFieldWidget(this.textRenderer, leftX, contentY, 240, 16, Text.literal(""));
        this.enchSearchField.setPlaceholder(Text.literal("Поиск чар..."));
        this.enchSearchField.setChangedListener(s -> { updateEnchantmentFilter(s); enchPage = 0; refreshEnchGrid(); });
        addEnchantment(this.enchSearchField);

        this.enchLevelInput = new TextFieldWidget(this.textRenderer, leftX + 244, contentY, 78, 16, Text.literal("10"));
        this.enchLevelInput.setText("10");
        addEnchantment(this.enchLevelInput);

        this.enchPrevBtn = ButtonWidget.builder(Text.literal("§e<"), b -> { if(enchPage > 0) { enchPage--; refreshEnchGrid(); } }).dimensions(leftX, contentY + 164, 22, 16).build();
        this.enchNextBtn = ButtonWidget.builder(Text.literal("§e>"), b -> { enchPage++; refreshEnchGrid(); }).dimensions(leftX + 300, contentY + 164, 22, 16).build();
        addEnchantment(enchPrevBtn);
        addEnchantment(enchNextBtn);

        addEnchantment(ButtonWidget.builder(Text.literal("§6★ ВСЕ 255 ★"), b -> {
            pushUndo();
            for (RegistryEntry<Enchantment> e : allEnchantments) pendingEnchantments.put(e, 255);
            refreshEnchGrid();
            refreshActiveEnchList();
        }).dimensions(leftX + 24, contentY + 164, 168, 16).build());

        addEnchantment(ButtonWidget.builder(Text.literal("§cОчистить"), b -> {
            pushUndo();
            pendingEnchantments.clear();
            refreshEnchGrid();
            refreshActiveEnchList();
        }).dimensions(leftX + 194, contentY + 164, 104, 16).build());

        addEnchantment(ButtonWidget.builder(Text.literal("§b📋 Скопировать список чар в чат"), b -> {
            if (client.player != null) {
                if (pendingEnchantments.isEmpty()) {
                    client.player.sendMessage(Text.literal("§7Зачарований нет"), false);
                } else {
                    client.player.sendMessage(Text.literal("§d=== Зачарования (" + pendingEnchantments.size() + ") ==="), false);
                    for (Map.Entry<RegistryEntry<Enchantment>, Integer> entry : pendingEnchantments.entrySet()) {
                        String nm = entry.getKey().value().description().getString();
                        client.player.sendMessage(Text.literal("§a- " + nm + " §f" + entry.getValue()), false);
                    }
                }
            }
        }).dimensions(leftX, contentY + 184, fullW, 16).build());

        refreshEnchGrid();
        refreshActiveEnchList();

        // ==========================================
        // 4. POTIONS
        // ==========================================
        this.effectSelectBtn = ButtonWidget.builder(getEffectBtnText(), b -> { if (!allEffects.isEmpty()) { currentEffectIndex = (currentEffectIndex + 1) % allEffects.size(); b.setMessage(getEffectBtnText()); } }).dimensions(leftX, contentY, fullW, 18).build();
        addPotion(this.effectSelectBtn);

        this.effectAmpField = new TextFieldWidget(this.textRenderer, leftX, contentY + 22, 130, 16, Text.literal("5"));
        this.effectAmpField.setText("5");
        addPotion(this.effectAmpField);

        this.infiniteToggleBtn = ButtonWidget.builder(Text.literal(isPotionInfinite ? "§a♾ ВЕЧНО" : "§e⏱ СЕК"), b -> {
            isPotionInfinite = !isPotionInfinite;
            b.setMessage(Text.literal(isPotionInfinite ? "§a♾ ВЕЧНО" : "§e⏱ СЕК"));
            effectDurationField.visible = !isPotionInfinite;
        }).dimensions(leftX + 134, contentY + 22, 188, 16).build();
        addPotion(this.infiniteToggleBtn);

        this.potionColorField = new TextFieldWidget(this.textRenderer, leftX, contentY + 42, 130, 16, Text.literal(""));
        this.potionColorField.setPlaceholder(Text.literal("Цвет HEX (#FF0000)"));
        this.potionColorField.setText(initPotionColor);
        addPotion(this.potionColorField);

        this.effectDurationField = new TextFieldWidget(this.textRenderer, leftX + 134, contentY + 42, 188, 16, Text.literal("300"));
        this.effectDurationField.setPlaceholder(Text.literal("Длительность (сек)"));
        this.effectDurationField.setText("300");
        this.effectDurationField.visible = !isPotionInfinite;
        addPotion(this.effectDurationField);

        addPotion(ButtonWidget.builder(Text.literal("§e+ Добавить эффект"), b -> {
            if (!allEffects.isEmpty()) {
                try {
                    int amp = Integer.parseInt(this.effectAmpField.getText().trim()) - 1;
                    int dur = isPotionInfinite ? -1 : (Integer.parseInt(this.effectDurationField.getText().trim()) * 20);
                    customPotionEffects.add(new StatusEffectInstance(allEffects.get(currentEffectIndex), dur, Math.max(0, amp), false, false, true));
                    refreshActivePotionList();
                } catch (Exception ignored) {}
            }
        }).dimensions(leftX, contentY + 64, 158, 18).build());

        addPotion(ButtonWidget.builder(Text.literal("§6★ ЗЕЛЬЕ БОГА ★"), b -> {
            pushUndo();
            customPotionEffects.clear();
            addGodEffect(StatusEffects.RESISTANCE, 4, -1);
            addGodEffect(StatusEffects.REGENERATION, 255, -1);
            addGodEffect(StatusEffects.FIRE_RESISTANCE, 0, -1);
            addGodEffect(StatusEffects.STRENGTH, 255, -1);
            addGodEffect(StatusEffects.SPEED, 2, -1);
            addGodEffect(StatusEffects.SATURATION, 255, -1);
            addGodEffect(StatusEffects.ABSORPTION, 10, -1);
            addGodEffect(StatusEffects.NIGHT_VISION, 0, -1);
            potionColorField.setText("#FFD700");
            refreshActivePotionList();
        }).dimensions(leftX + 164, contentY + 64, 158, 18).build());

        addPotion(ButtonWidget.builder(Text.literal("§cОчистить эффекты"), b -> {
            pushUndo();
            customPotionEffects.clear();
            refreshActivePotionList();
        }).dimensions(leftX, contentY + 86, 158, 16).build());

        addPotion(ButtonWidget.builder(Text.literal("§b📋 Список эффектов в чат"), b -> {
            if (client.player != null) {
                if (customPotionEffects.isEmpty()) {
                    client.player.sendMessage(Text.literal("§7Эффектов нет"), false);
                } else {
                    client.player.sendMessage(Text.literal("§d=== Эффекты (" + customPotionEffects.size() + ") ==="), false);
                    for (StatusEffectInstance inst : customPotionEffects) {
                        String nm = inst.getEffectType().value().getName().getString();
                        client.player.sendMessage(Text.literal("§a- " + nm + " §f" + (inst.getAmplifier() + 1) + " §7(§f" + inst.getDuration() + "§7т)"), false);
                    }
                }
            }
        }).dimensions(leftX + 164, contentY + 86, 158, 16).build());

        refreshActivePotionList();

        // ==========================================
        // 5. LORE
        // ==========================================
        this.lorePagePrevBtn = ButtonWidget.builder(Text.literal("§e<"), b -> changeLorePage(-1)).dimensions(leftX, contentY, 22, 16).build();
        addLore(this.lorePagePrevBtn);
        this.lorePageNextBtn = ButtonWidget.builder(Text.literal("§e>"), b -> changeLorePage(1)).dimensions(leftX + 24, contentY, 22, 16).build();
        addLore(this.lorePageNextBtn);

        addLore(ButtonWidget.builder(Text.literal("§a+ 5 Строк"), b -> { saveCurrentLorePage(); for (int i = 0; i < 5; i++) loreLines.add(""); changeLorePage(1); }).dimensions(leftX + 48, contentY, 84, 16).build());

        addLore(ButtonWidget.builder(Text.literal("§bГрадиент"), b -> {
            saveCurrentLorePage();
            int targetIdx = getTargetLoreIndex();
            TextFieldWidget tf = loreFields[targetIdx];
            String currentText = (tf != null && !tf.getText().isEmpty()) ? tf.getText() : "Описание";

            if (this.client != null) {
                this.client.setScreen(new GradientDialogScreen(this, currentText, previewStack, res -> {
                    pushUndo();
                    int base = lorePage * 5;
                    while (loreLines.size() <= base + targetIdx) loreLines.add("");
                    loreLines.set(base + targetIdx, res);
                    if (loreFields[targetIdx] != null) loreFields[targetIdx].setText(res);
                }));
            }
        }).dimensions(leftX + 134, contentY, 84, 16).build());

        addLore(ButtonWidget.builder(Text.literal("§c🧹 Очистить"), b -> {
            pushUndo();
            loreLines.clear();
            while (loreLines.size() < 5) loreLines.add("");
            lorePage = 0;
            loadLorePage();
        }).dimensions(leftX + 220, contentY, 102, 16).build());

        for (int i = 0; i < 5; i++) {
            final int fieldIdx = i;
            this.loreFields[i] = new TextFieldWidget(this.textRenderer, leftX + 18, contentY + 22 + (i * 20), 304, 16, Text.literal(""));
            this.loreFields[i].setMaxLength(4096);
            this.loreFields[i].setChangedListener(s -> { activeLoreFieldIndex = fieldIdx; saveCurrentLorePage(); });
            addLore(this.loreFields[i]);
        }
        loadLorePage();

        for (int i = 0; i < colors.length; i++) {
            final String code = colors[i];
            addLore(ButtonWidget.builder(Text.literal(colorNames[i]), b -> {
                int targetIdx = getTargetLoreIndex();
                TextFieldWidget tf = loreFields[targetIdx];
                if (tf != null) { tf.setText(tf.getText() + code); saveCurrentLorePage(); }
            }).dimensions(leftX + (i * 40), contentY + 130, 38, 15).build());
        }

        // ==========================================
        // 6. UTILS
        // ==========================================
        int uw = 104, ug = 5;
        addUtil(ButtonWidget.builder(Text.literal("§b📦 Стак x64"), b -> { this.forcedCount = 64; this.previewStack.set(DataComponentTypes.MAX_STACK_SIZE, 64); b.setMessage(Text.literal("§a✔ x64")); }).dimensions(leftX, contentY, uw, 18).build());
        addUtil(ButtonWidget.builder(Text.literal("§e🍕 Съедобный"), b -> { FoodComponent food = new FoodComponent.Builder().nutrition(20).saturationModifier(20.0f).alwaysEdible().build(); previewStack.set(DataComponentTypes.FOOD, food); b.setMessage(Text.literal("§a✔ Еда!")); }).dimensions(leftX + uw + ug, contentY, uw, 18).build());
        addUtil(ButtonWidget.builder(Text.literal("§d💰 0 XP"), b -> { previewStack.set(DataComponentTypes.REPAIR_COST, 0); b.setMessage(Text.literal("§a✔ 0 XP")); }).dimensions(leftX + (uw + ug) * 2, contentY, uw, 18).build());

        this.headNameField = new TextFieldWidget(this.textRenderer, leftX, contentY + 26, 216, 16, Text.literal(""));
        this.headNameField.setPlaceholder(Text.literal("Ник головы (игрока)"));
        addUtil(this.headNameField);

        addUtil(ButtonWidget.builder(Text.literal("§aГолова"), b -> {
            String name = headNameField.getText().trim();
            if (!name.isEmpty()) { setPlayerHeadProfile(previewStack, name); b.setMessage(Text.literal("§a✔")); }
        }).dimensions(leftX + 220, contentY + 26, 102, 16).build());

        this.hexColorField = new TextFieldWidget(this.textRenderer, leftX, contentY + 48, 216, 16, Text.literal(""));
        this.hexColorField.setPlaceholder(Text.literal("HEX-цвет (#FF0000)"));
        addUtil(this.hexColorField);

        addUtil(ButtonWidget.builder(Text.literal("§aПокрасить"), b -> {
            try {
                String hex = hexColorField.getText().replace("#", "").trim();
                int color = Integer.parseInt(hex, 16);
                previewStack.set(DataComponentTypes.DYED_COLOR, new DyedColorComponent(color));
                b.setMessage(Text.literal("§a✔"));
            } catch (Exception ignored) {}
        }).dimensions(leftX + 220, contentY + 48, 102, 16).build());

        addUtil(ButtonWidget.builder(Text.literal("§d🚀 Ракета (Полет 10)"), b -> {
            previewStack.set(DataComponentTypes.FIREWORKS, new FireworksComponent(10, List.of()));
            b.setMessage(Text.literal("§a✔ Полет 10!"));
        }).dimensions(leftX, contentY + 72, fullW, 18).build());

        addUtil(ButtonWidget.builder(Text.literal("§6🖐 Выдать в левую руку"), b -> {
            if (this.client != null) {
                ItemEditorClient.giveCreativeStackToOffhand(this.client, buildEditedStack());
                b.setMessage(Text.literal("§a✔ OK"));
            }
        }).dimensions(leftX, contentY + 96, fullW, 18).build());

        addUtil(ButtonWidget.builder(Text.literal("§e📋 Скопировать /give в буфер"), b -> exportGiveCommand()).dimensions(leftX, contentY + 120, fullW, 18).build());

        // ==========================================
        // 7. NBT
        // ==========================================
        this.nbtCodeField = new TextFieldWidget(this.textRenderer, leftX, contentY, fullW, 124, Text.literal(""));
        this.nbtCodeField.setMaxLength(32000);
        this.nbtCodeField.setEditable(true);
        this.nbtCodeField.setChangedListener(s -> { if (!updatingNbtField) isNbtDirty = true; });
        addNbt(this.nbtCodeField);

        addNbt(ButtonWidget.builder(Text.literal("§b📋 Копировать код"), b -> {
            if (this.client != null) { this.client.keyboard.setClipboard(nbtCodeField.getText()); b.setMessage(Text.literal("§a✔ Скопировано!")); }
        }).dimensions(leftX, contentY + 130, 158, 16).build());

        addNbt(ButtonWidget.builder(Text.literal("§e📥 Вставить из буфера"), b -> {
            if (this.client != null) { nbtCodeField.setText(this.client.keyboard.getClipboard()); isNbtDirty = true; b.setMessage(Text.literal("§a✔ Вставлено!")); }
        }).dimensions(leftX + 164, contentY + 130, 158, 16).build());

        addNbt(ButtonWidget.builder(Text.literal("§c⚡ Применить код к предмету"), b -> {
            pushUndo();
            applyNbtChanges();
            b.setMessage(Text.literal("§a✔ Код применен!"));
        }).dimensions(leftX, contentY + 152, fullW, 18).build());

        // ==========================================
        // 8. PRESETS
        // ==========================================
        loadPresetsFromFile();
        this.presetNameField = new TextFieldWidget(this.textRenderer, leftX, contentY, fullW, 16, Text.literal(""));
        this.presetNameField.setPlaceholder(Text.literal("Имя пресета..."));
        addPreset(this.presetNameField);

        addPreset(ButtonWidget.builder(Text.literal("§a💾 Сохранить текущий предмет как пресет"), b -> saveCurrentToPreset()).dimensions(leftX, contentY + 20, fullW, 18).build());

        this.presetSelectBtn = ButtonWidget.builder(getPresetBtnText(), b -> {
            if (!savedPresets.isEmpty()) { currentPresetIndex = (currentPresetIndex + 1) % savedPresets.size(); b.setMessage(getPresetBtnText()); }
        }).dimensions(leftX, contentY + 42, fullW, 18).build();
        addPreset(this.presetSelectBtn);

        addPreset(ButtonWidget.builder(Text.literal("§6⚡ Выдать выбранный пресет в руку"), b -> loadSelectedPreset()).dimensions(leftX, contentY + 64, fullW, 20).build());

        addPreset(ButtonWidget.builder(Text.literal("§c🗑 Удалить выбранный пресет"), b -> {
            deleteSelectedPreset();
            b.setMessage(Text.literal("§a✔ Удален"));
        }).dimensions(leftX, contentY + 88, fullW, 16).build());

        addPreset(ButtonWidget.builder(Text.literal("§b📋 Экспорт пресета в буфер"), b -> {
            exportSelectedPreset();
            b.setMessage(Text.literal("§a✔ Скопировано"));
        }).dimensions(leftX, contentY + 108, 158, 16).build());

        addPreset(ButtonWidget.builder(Text.literal("§e📥 Импорт пресета из буфера"), b -> {
            boolean ok = importPresetFromClipboard();
            b.setMessage(Text.literal(ok ? "§a✔ Добавлен" : "§c✖ Ошибка"));
        }).dimensions(leftX + 164, contentY + 108, 158, 16).build());

        // ==========================================
        // 9. EXTRA (Фаза 2 + 3B)
        // ==========================================
        // Строка 1: ITEM_NAME
        this.internalNameField = new TextFieldWidget(this.textRenderer, leftX, contentY, 246, 15, Text.literal(""));
        this.internalNameField.setPlaceholder(Text.literal("ITEM_NAME — внутреннее имя предмета"));
        this.internalNameField.setText(initInternalName);
        addExtra(this.internalNameField);
        addExtra(ButtonWidget.builder(Text.literal("§aУст"), b -> {
            String n = internalNameField.getText().trim();
            if (!n.isEmpty()) { previewStack.set(DataComponentTypes.ITEM_NAME, GradientUtils.parseFormatting(n)); b.setMessage(Text.literal("§a✔")); }
            else { previewStack.remove(DataComponentTypes.ITEM_NAME); b.setMessage(Text.literal("§a✔ -")); }
        }).dimensions(leftX + 250, contentY, 72, 15).build());

        // Строка 2: Прочность, КД, Свечение
        this.maxDamageField = new TextFieldWidget(this.textRenderer, leftX, contentY + 20, 76, 15, Text.literal(""));
        this.maxDamageField.setPlaceholder(Text.literal("Прочность"));
        this.maxDamageField.setText(initMaxDamage);
        addExtra(this.maxDamageField);
        addExtra(ButtonWidget.builder(Text.literal("§aУст"), b -> {
            try {
                int v = Math.max(1, Integer.parseInt(maxDamageField.getText().trim()));
                previewStack.set(DataComponentTypes.MAX_DAMAGE, v);
                previewStack.set(DataComponentTypes.DAMAGE, 0);
                b.setMessage(Text.literal("§a✔ " + v));
            } catch (Exception ignored) {}
        }).dimensions(leftX + 78, contentY + 20, 36, 15).build());
        addExtra(ButtonWidget.builder(Text.literal("§cСн"), b -> {
            previewStack.remove(DataComponentTypes.MAX_DAMAGE);
            previewStack.remove(DataComponentTypes.DAMAGE);
            b.setMessage(Text.literal("§a✔"));
        }).dimensions(leftX + 116, contentY + 20, 32, 15).build());

        this.cooldownField = new TextFieldWidget(this.textRenderer, leftX + 152, contentY + 20, 64, 15, Text.literal(""));
        this.cooldownField.setPlaceholder(Text.literal("КД (сек)"));
        this.cooldownField.setText(initCooldown);
        addExtra(this.cooldownField);
        addExtra(ButtonWidget.builder(Text.literal("§aУст"), b -> {
            try {
                float v = Float.parseFloat(cooldownField.getText().trim().replace(",", "."));
                applyUseCooldown(previewStack, v);
                b.setMessage(Text.literal("§a✔ " + v + "с"));
            } catch (Exception ignored) {}
        }).dimensions(leftX + 218, contentY + 20, 38, 15).build());

        this.glintExtraBtn = ButtonWidget.builder(getGlintText(), b -> {
            this.forceGlint = !this.forceGlint;
            b.setMessage(getGlintText());
            if (glintBtn != null) glintBtn.setMessage(getGlintText());
        }).dimensions(leftX + 260, contentY + 20, 62, 15).build();
        addExtra(this.glintExtraBtn);

        // Строка 3: ENCHANTABLE + Режим книги
        this.enchantLevelField = new TextFieldWidget(this.textRenderer, leftX, contentY + 40, 88, 15, Text.literal(""));
        this.enchantLevelField.setPlaceholder(Text.literal("ENCHANTABLE"));
        this.enchantLevelField.setText(initEnchantable);
        addExtra(this.enchantLevelField);
        addExtra(ButtonWidget.builder(Text.literal("§aУст"), b -> {
            try {
                int v = Math.max(0, Integer.parseInt(enchantLevelField.getText().trim()));
                applyEnchantable(previewStack, v);
                b.setMessage(Text.literal("§a✔ " + v));
            } catch (Exception ignored) {}
        }).dimensions(leftX + 90, contentY + 40, 36, 15).build());

        this.storedEnchBtn = ButtonWidget.builder(getStoredEnchText(), b -> {
            applyStoredEnchantments = !applyStoredEnchantments;
            b.setMessage(getStoredEnchText());
        }).dimensions(leftX + 130, contentY + 40, 192, 15).build();
        addExtra(this.storedEnchBtn);

        // Строка 4: Ремонт + Слот экипировки
        this.repairableField = new TextFieldWidget(this.textRenderer, leftX, contentY + 60, 186, 15, Text.literal(""));
        this.repairableField.setPlaceholder(Text.literal("Ремонт (ID, напр. diamond)"));
        this.repairableField.setText(initRepairable);
        addExtra(this.repairableField);
        addExtra(ButtonWidget.builder(Text.literal("§aУст"), b -> {
            boolean ok = applyRepairable(previewStack, repairableField.getText());
            b.setMessage(Text.literal(ok ? "§a✔" : "§c✖"));
        }).dimensions(leftX + 188, contentY + 60, 38, 15).build());
        addExtra(ButtonWidget.builder(Text.literal("§cСн"), b -> {
            applyRepairable(previewStack, "");
            b.setMessage(Text.literal("§a✔"));
        }).dimensions(leftX + 228, contentY + 60, 30, 15).build());

        this.equippableBtn = ButtonWidget.builder(Text.literal("§bСлот: " + EQUIPPABLE_NAMES[equippableSlotIdx]), b -> {
            equippableSlotIdx = (equippableSlotIdx + 1) % EQUIPPABLE_SLOTS.length;
            b.setMessage(Text.literal("§bСлот: " + EQUIPPABLE_NAMES[equippableSlotIdx]));
            applyEquippable(previewStack, EQUIPPABLE_SLOTS[equippableSlotIdx]);
        }).dimensions(leftX + 260, contentY + 60, 62, 15).build();
        addExtra(this.equippableBtn);

        // Строка 5: Шалкер (CONTAINER) + применить слот
        this.containerItemField = new TextFieldWidget(this.textRenderer, leftX, contentY + 80, 186, 15, Text.literal(""));
        this.containerItemField.setPlaceholder(Text.literal("В шалкер (ID предмета)"));
        addExtra(this.containerItemField);
        addExtra(ButtonWidget.builder(Text.literal("§aДоб"), b -> {
            boolean ok = addToContainer(previewStack, containerItemField.getText());
            b.setMessage(Text.literal(ok ? "§a✔ +1" : "§c✖"));
        }).dimensions(leftX + 188, contentY + 80, 38, 15).build());
        addExtra(ButtonWidget.builder(Text.literal("§cОч"), b -> {
            clearContainer(previewStack);
            b.setMessage(Text.literal("§a✔ очищ."));
        }).dimensions(leftX + 228, contentY + 80, 30, 15).build());

        addExtra(ButtonWidget.builder(Text.literal("§d✦ Слот"), b -> {
            boolean ok = applyEquippable(previewStack, EQUIPPABLE_SLOTS[equippableSlotIdx]);
            b.setMessage(Text.literal(ok ? "§a✔ " + EQUIPPABLE_NAMES[equippableSlotIdx] : "§c✖"));
        }).dimensions(leftX + 260, contentY + 80, 62, 15).build());

        // ==========================================
        // ПРАВАЯ ПАНЕЛЬ: КНОПКИ ДЕЙСТВИЙ
        // ==========================================
        int rightActionX = startX + 354;
        int actionBtnW = 136;
        int actionsStartY = startY + 47 + 152;

        this.addDrawableChild(ButtonWidget.builder(Text.literal("§a✔ ПРИМЕНИТЬ"), b -> applyChanges()).dimensions(rightActionX, actionsStartY, actionBtnW, 20).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("§6🖐 В левую руку"), b -> {
            if (this.client != null) {
                ItemEditorClient.giveCreativeStackToOffhand(this.client, buildEditedStack());
                b.setMessage(Text.literal("§a✔ OK"));
            }
        }).dimensions(rightActionX, actionsStartY + 22, actionBtnW, 16).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("§c✖ Закрыть"), b -> this.close()).dimensions(rightActionX, actionsStartY + 40, actionBtnW, 16).build());

        setTab(currentTab);
    }

    private void refreshActiveEnchList() {
        for (ClickableWidget w : activeEnchWidgets) {
            enchantmentWidgets.remove(w);
            this.remove(w);
        }
        activeEnchWidgets.clear();
        if (pendingEnchantments.isEmpty()) return;

        int startX = (this.width - W) / 2 + 16;
        int startY = (this.height - H) / 2 + 54;

        int idx = 0;
        for (Map.Entry<RegistryEntry<Enchantment>, Integer> entry : pendingEnchantments.entrySet()) {
            if (idx >= 8) break;
            final RegistryEntry<Enchantment> ench = entry.getKey();
            final int lvl = entry.getValue();
            String nm = ench.value().description().getString();
            String shortNm = textRenderer.trimToWidth(nm, 52);
            int col = idx % 4;
            int row = idx / 4;
            int bw = 76, bh = 15, gap = 4;
            int x = startX + col * (bw + gap);
            int y = startY + 106 + row * (bh + 2);
            ButtonWidget btn = ButtonWidget.builder(Text.literal("§c✖ §a" + shortNm + " " + lvl), b -> {
                pendingEnchantments.remove(ench);
                refreshActiveEnchList();
                refreshEnchGrid();
            }).dimensions(x, y, bw, bh).build();
            btn.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Клик — убрать " + nm)));
            btn.visible = (currentTab == Tab.ENCHANTMENTS);
            activeEnchWidgets.add(btn);
            addEnchantment(btn);
            idx++;
        }
    }

    private void refreshActivePotionList() {
        for (ClickableWidget w : activePotionWidgets) {
            potionWidgets.remove(w);
            this.remove(w);
        }
        activePotionWidgets.clear();
        if (customPotionEffects.isEmpty()) return;

        int startX = (this.width - W) / 2 + 16;
        int startY = (this.height - H) / 2 + 54;

        int idx = 0;
        for (int i = 0; i < customPotionEffects.size() && idx < 6; i++) {
            final int effectIdx = i;
            StatusEffectInstance inst = customPotionEffects.get(i);
            String nm = inst.getEffectType().value().getName().getString();
            String shortNm = textRenderer.trimToWidth(nm, 78);
            int col = idx % 3;
            int row = idx / 3;
            int bw = 104, bh = 15, gap = 5;
            int x = startX + col * (bw + gap);
            int y = startY + 140 + row * (bh + 2);
            ButtonWidget btn = ButtonWidget.builder(Text.literal("§c✖ §a" + shortNm + " " + (inst.getAmplifier() + 1)), b -> {
                if (effectIdx < customPotionEffects.size()) {
                    customPotionEffects.remove(effectIdx);
                    refreshActivePotionList();
                }
            }).dimensions(x, y, bw, bh).build();
            btn.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Клик — убрать " + nm)));
            btn.visible = (currentTab == Tab.POTIONS);
            activePotionWidgets.add(btn);
            addPotion(btn);
            idx++;
        }
    }

    private void generateRandomArtifact() {
        pushUndo();
        Random rnd = new Random();

        String[] prefixes = {"Легендарный", "Проклятый", "Божественный", "Древний", "Мистический", "Кровавый", "Тёмный", "Королевский"};
        String[] nouns = {"Клинок", "Меч", "Топор", "Посох", "Артефакт", "Молот", "Кинжал", "Скипетр"};
        String baseName = prefixes[rnd.nextInt(prefixes.length)] + " " + nouns[rnd.nextInt(nouns.length)];

        int c1 = rnd.nextInt(0xFFFFFF + 1);
        int c2 = rnd.nextInt(0xFFFFFF + 1);
        String gradientName = GradientUtils.applyGradient(baseName, c1, c2, GradientUtils.Format.SPIGOT_AMPERSAND,
                true, false, false, false);

        ItemStack randStack = this.previewStack.copy();
        randStack.set(DataComponentTypes.CUSTOM_NAME, GradientUtils.parseFormatting(gradientName));

        if (!allEnchantments.isEmpty()) {
            ItemEnchantmentsComponent.Builder eb = new ItemEnchantmentsComponent.Builder(ItemEnchantmentsComponent.DEFAULT);
            int count = 4 + rnd.nextInt(5);
            for (int i = 0; i < count; i++) {
                RegistryEntry<Enchantment> ench = allEnchantments.get(rnd.nextInt(allEnchantments.size()));
                eb.set(ench, 1 + rnd.nextInt(255));
            }
            randStack.set(DataComponentTypes.ENCHANTMENTS, eb.build());
        }

        if (client != null && client.world != null) {
            AttributeModifiersComponent.Builder ab = AttributeModifiersComponent.builder();
            var attrRegistry = client.world.getRegistryManager().getOrThrow(RegistryKeys.ATTRIBUTE);
            isPercentageMode = true;
            addAttribute(ab, attrRegistry, "attack_damage", String.valueOf(100 + rnd.nextInt(900)), "attack_damage");
            addAttribute(ab, attrRegistry, "attack_speed", String.valueOf(50 + rnd.nextInt(400)), "attack_speed");
            addAttribute(ab, attrRegistry, "max_health", String.valueOf(50 + rnd.nextInt(450)), "max_health");
            addAttribute(ab, attrRegistry, "movement_speed", String.valueOf(10 + rnd.nextInt(190)), "movement_speed");
            addAttribute(ab, attrRegistry, "armor", String.valueOf(50 + rnd.nextInt(450)), "armor");
            addAttribute(ab, attrRegistry, "armor_toughness", String.valueOf(20 + rnd.nextInt(200)), "armor_toughness");
            addAttribute(ab, attrRegistry, "attack_knockback", String.valueOf(50 + rnd.nextInt(250)), "knockback");
            addAttribute(ab, attrRegistry, "entity_interaction_range", String.valueOf(50 + rnd.nextInt(250)), "entity_reach");
            addAttribute(ab, attrRegistry, "scale", String.valueOf(100 + rnd.nextInt(200)), "scale");
            randStack.set(DataComponentTypes.ATTRIBUTE_MODIFIERS, ab.build());
        }

        randStack.set(DataComponentTypes.RARITY, RARITIES[rnd.nextInt(RARITIES.length)]);
        if (rnd.nextBoolean()) randStack.set(DataComponentTypes.UNBREAKABLE, Unit.INSTANCE);
        if (rnd.nextBoolean()) randStack.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);

        this.previewStack = randStack;
        readMemoryFromStack(randStack);
        this.init();
    }

    private void deleteSelectedPreset() {
        if (savedPresets.isEmpty() || client == null) return;
        savedPresets.remove(currentPresetIndex);
        if (savedPresets.isEmpty()) currentPresetIndex = 0;
        else currentPresetIndex %= savedPresets.size();
        rewritePresetsFile();
        if (presetSelectBtn != null) presetSelectBtn.setMessage(getPresetBtnText());
    }

    private void exportSelectedPreset() {
        if (savedPresets.isEmpty() || client == null) return;
        client.keyboard.setClipboard(savedPresets.get(currentPresetIndex));
    }

    private boolean importPresetFromClipboard() {
        if (client == null || client.world == null) return false;
        try {
            String clip = client.keyboard.getClipboard().trim();
            if (clip.isEmpty()) return false;
            String name;
            String nbtStr;
            if (clip.contains(":::")) {
                String[] parts = clip.split(":::", 2);
                name = parts[0];
                nbtStr = parts[1];
            } else {
                name = "Импорт_" + (savedPresets.size() + 1);
                nbtStr = clip;
            }
            NbtCompound comp = StringNbtReader.readCompound(nbtStr);
            ItemStack st = decodeStack(comp);
            if (st.isEmpty()) return false;
            File file = new File(client.runDirectory, "item_presets_1.21.txt");
            Files.writeString(file.toPath(), name + ":::" + nbtStr + "\n",
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            loadPresetsFromFile();
            if (presetSelectBtn != null) presetSelectBtn.setMessage(getPresetBtnText());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void rewritePresetsFile() {
        if (client == null) return;
        try {
            File file = new File(client.runDirectory, "item_presets_1.21.txt");
            StringBuilder sb = new StringBuilder();
            for (String s : savedPresets) sb.append(s).append("\n");
            Files.writeString(file.toPath(), sb.toString(),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
        } catch (Exception ignored) {}
    }

    private Text getStoredEnchText() {
        return Text.literal("§bРежим: " + (applyStoredEnchantments ? "§eКНИГА (STORED)" : "§aПРЕДМЕТ (ENCHANT)"));
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (this.getFocused() instanceof TextFieldWidget tf && tf.visible && tf.isFocused()) {
            return super.keyPressed(input);
        }
        int keyCode = input.key();
        boolean ctrl = client != null && (InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_LEFT_CONTROL)
                || InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_RIGHT_CONTROL));

        if (ctrl && keyCode == GLFW.GLFW_KEY_Z) { performUndo(); return true; }
        if (ctrl && keyCode == GLFW.GLFW_KEY_Y) { performRedo(); return true; }
        if (keyCode == GLFW.GLFW_KEY_X) { copyFromTarget(); return true; }
        if (keyCode == GLFW.GLFW_KEY_C) {
            ItemStack currentStack = buildEditedStack();
            ItemEditorClient.copyToClipboard(this.client, currentStack);
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (currentTab == Tab.ENCHANTMENTS) {
            int itemsPerPage = ENCH_GRID_COLS * ENCH_GRID_ROWS;
            int maxPage = Math.max(0, (filteredEnchantments.size() - 1) / itemsPerPage);
            if (verticalAmount > 0 && enchPage > 0) { enchPage--; refreshEnchGrid(); return true; }
            else if (verticalAmount < 0 && enchPage < maxPage) { enchPage++; refreshEnchGrid(); return true; }
        } else if (currentTab == Tab.LORE) {
            if (verticalAmount > 0) { changeLorePage(-1); return true; }
            else if (verticalAmount < 0) { changeLorePage(1); return true; }
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    private void copyFromTarget() {
        if (this.client == null || this.client.player == null || this.client.world == null) return;
        HitResult hit = this.client.crosshairTarget;
        if (hit == null || hit.getType() == HitResult.Type.MISS) {
            this.client.player.sendMessage(Text.literal("§cНи на что не смотришь"), true);
            return;
        }
        ItemStack copied = ItemStack.EMPTY;
        String source = "";
        if (hit.getType() == HitResult.Type.ENTITY) {
            EntityHitResult entityHit = (EntityHitResult) hit;
            Entity entity = entityHit.getEntity();
            if (entity instanceof ItemEntity itemEntity) {
                copied = itemEntity.getStack().copy();
                source = "земля";
            } else if (entity instanceof ItemFrameEntity frame) {
                copied = frame.getHeldItemStack().copy();
                source = "рамка";
            } else if (entity instanceof LivingEntity living) {
                copied = living.getMainHandStack().copy();
                source = "правая рука";
                if (copied.isEmpty()) { copied = living.getOffHandStack().copy(); source = "левая рука"; }
                if (copied.isEmpty()) {
                    EquipmentSlot[] armorSlots = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };
                    for (EquipmentSlot slot : armorSlots) {
                        ItemStack armor = living.getEquippedStack(slot).copy();
                        if (!armor.isEmpty()) { copied = armor; source = slotRu(slot); break; }
                    }
                }
                if (copied.isEmpty() && entity instanceof Merchant merchant) {
                    TradeOfferList offers = merchant.getOffers();
                    if (offers != null && !offers.isEmpty()) {
                        TradeOffer offer = offers.get(0);
                        copied = offer.getSellItem().copy();
                        source = "сделка";
                        if (copied.isEmpty() && offer.getFirstBuyItem() != null) {
                            copied = offer.getFirstBuyItem().item().value().getDefaultStack();
                        }
                    }
                }
            }
        } else if (hit.getType() == HitResult.Type.BLOCK) {
            BlockHitResult blockHit = (BlockHitResult) hit;
            BlockPos pos = blockHit.getBlockPos();
            BlockEntity blockEntity = this.client.world.getBlockEntity(pos);
            if (blockEntity instanceof Inventory inventory) {
                for (int i = 0; i < inventory.size(); i++) {
                    ItemStack stackInSlot = inventory.getStack(i);
                    if (!stackInSlot.isEmpty()) { copied = stackInSlot.copy(); source = "контейнер"; break; }
                }
            }
        }
        if (copied.isEmpty()) {
            this.client.player.sendMessage(Text.literal("§cУ цели нет предмета для копирования"), true);
            return;
        }
        boolean ok = ItemEditorClient.instantGiveToFreeSlot(this.client, copied);
        if (ok) {
            String src = source.isEmpty() ? "" : " §7[" + source + "]";
            this.client.player.sendMessage(Text.literal("§a✔ Скопировано: §f" + copied.getName().getString() + " §7x" + copied.getCount() + src), true);
        }
    }

    private String slotRu(EquipmentSlot slot) {
        if (slot == EquipmentSlot.HEAD) return "шлем";
        if (slot == EquipmentSlot.CHEST) return "нагрудник";
        if (slot == EquipmentSlot.LEGS) return "штаны";
        if (slot == EquipmentSlot.FEET) return "ботинки";
        return "броня";
    }

    private void refreshEnchGrid() {
        for (ClickableWidget w : enchGridWidgets) {
            enchantmentWidgets.remove(w);
            this.remove(w);
        }
        enchGridWidgets.clear();
        int itemsPerPage = ENCH_GRID_COLS * ENCH_GRID_ROWS;
        int maxPage = Math.max(0, (filteredEnchantments.size() - 1) / itemsPerPage);
        if (enchPage > maxPage) enchPage = maxPage;
        if (enchPage < 0) enchPage = 0;
        int startX = (this.width - W) / 2 + 16;
        int startY = (this.height - H) / 2 + 54 + 20;
        int startIdx = enchPage * itemsPerPage;
        for (int i = 0; i < itemsPerPage; i++) {
            int idx = startIdx + i;
            if (idx >= filteredEnchantments.size()) break;
            RegistryEntry<Enchantment> ench = filteredEnchantments.get(idx);
            int col = i % ENCH_GRID_COLS;
            int row = i / ENCH_GRID_COLS;
            int btnW = 76, btnH = 18, gapX = 4, gapY = 4;
            int x = startX + (col * (btnW + gapX));
            int y = startY + (row * (btnH + gapY));
            boolean hasEnch = pendingEnchantments.containsKey(ench);
            String fullName = ench.value().description().getString();
            String displayName = textRenderer.trimToWidth(fullName, btnW - 4);
            if (!displayName.equals(fullName)) displayName += "..";
            ButtonWidget btn = ButtonWidget.builder(Text.literal(hasEnch ? "§a" + displayName : displayName), b -> {
                try {
                    int lvl = Math.max(1, Math.min(255, Integer.parseInt(enchLevelInput.getText().trim())));
                    if (pendingEnchantments.containsKey(ench)) pendingEnchantments.remove(ench);
                    else pendingEnchantments.put(ench, lvl);
                    refreshEnchGrid();
                    refreshActiveEnchList();
                } catch (Exception ignored) {}
            }).dimensions(x, y, btnW, btnH).build();
            btn.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal(fullName)));
            btn.visible = (currentTab == Tab.ENCHANTMENTS);
            enchGridWidgets.add(btn);
            addEnchantment(btn);
        }
        if (enchPrevBtn != null) enchPrevBtn.active = enchPage > 0;
        if (enchNextBtn != null) enchNextBtn.active = enchPage < maxPage;
    }

    private void applyNbtChanges() {
        if (!isNbtDirty || client == null || client.world == null) return;
        try {
            String rawNbt = nbtCodeField.getText().trim();
            if (rawNbt.isEmpty()) return;
            NbtCompound parsedNbt = StringNbtReader.readCompound(rawNbt);
            ItemStack newStack = decodeStack(parsedNbt);
            if (!newStack.isEmpty()) {
                this.previewStack = newStack;
                this.forcedCount = newStack.getCount();
                readMemoryFromStack(this.previewStack);
                isNbtDirty = false;
            } else {
                if (client.player != null) client.player.sendMessage(Text.literal("§cОшибка: Неверный формат NBT"), true);
            }
        } catch (Exception e) {
            if (client.player != null) client.player.sendMessage(Text.literal("§cОшибка парсинга NBT: " + e.getMessage()), true);
        }
    }

    private void changeLorePage(int delta) {
        saveCurrentLorePage();
        int maxPage = Math.max(0, (loreLines.size() - 1) / 5);
        lorePage = Math.max(0, Math.min(maxPage, lorePage + delta));
        loadLorePage();
    }

    private void saveCurrentLorePage() {
        int base = lorePage * 5;
        for (int i = 0; i < 5; i++) {
            if (loreFields[i] != null) {
                while (loreLines.size() <= base + i) loreLines.add("");
                loreLines.set(base + i, loreFields[i].getText());
            }
        }
    }

    private void loadLorePage() {
        int base = lorePage * 5;
        for (int i = 0; i < 5; i++) {
            if (loreFields[i] != null) {
                String val = (base + i < loreLines.size()) ? loreLines.get(base + i) : "";
                loreFields[i].setText(val);
            }
        }
    }

    private String getModeBtnText() {
        return isPercentageMode ? "§eРежим: §a％ ПРОЦЕНТЫ" : "§eРежим: §b＋ ЧИСЛА";
    }

    private void generateRainbowName() {
        String raw = this.nameField.getText().replaceAll("&[0-9a-fk-or]", "");
        if (raw.isEmpty()) raw = "Артефакт";
        String[] rainbow = {"&c", "&6", "&e", "&a", "&b", "&9", "&d"};
        StringBuilder sb = new StringBuilder();
        int idx = 0;
        for (char c : raw.toCharArray()) {
            if (c == ' ') sb.append(' ');
            else { sb.append(rainbow[idx % rainbow.length]).append("&l").append(c); idx++; }
        }
        this.nameField.setText(sb.toString());
        this.initName = this.nameField.getText();
    }

    private void addGodEffect(RegistryEntry<StatusEffect> effect, int amp, int dur) {
        customPotionEffects.add(new StatusEffectInstance(effect, dur, amp, false, false, true));
    }

    private void exportGiveCommand() {
        if (this.client == null || this.client.world == null) return;
        try {
            ItemStack stack = buildEditedStack();
            NbtCompound nbt = encodeStack(stack);
            String itemId = Registries.ITEM.getId(stack.getItem()).toString();
            String giveCmd = "/give @p " + itemId;
            if (nbt.contains("components")) {
                NbtCompound comps = nbt.getCompound("components").orElse(null);
                if (comps != null) {
                    StringBuilder compStr = new StringBuilder();
                    for (String key : comps.getKeys()) {
                        if (compStr.length() > 0) compStr.append(",");
                        compStr.append(key).append("=").append(comps.get(key).toString());
                    }
                    if (compStr.length() > 0) giveCmd += "[" + compStr + "]";
                }
            }
            giveCmd += " " + stack.getCount();
            this.client.keyboard.setClipboard(giveCmd);
            if (this.client.player != null) this.client.player.sendMessage(Text.literal("§a✔ /give скопирован!"), true);
        } catch (Exception ignored) {}
    }

    private void saveCurrentToPreset() {
        String name = this.presetNameField.getText().trim();
        if (name.isEmpty() || client == null || client.world == null) return;
        try {
            File file = new File(client.runDirectory, "item_presets_1.21.txt");
            ItemStack stack = buildEditedStack();
            NbtCompound nbt = encodeStack(stack);
            String line = name + ":::" + nbt.toString() + "\n";
            Files.writeString(file.toPath(), line, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            loadPresetsFromFile();
            this.presetSelectBtn.setMessage(getPresetBtnText());
            if (client.player != null) client.player.sendMessage(Text.literal("§a✔ Пресет сохранен!"), true);
        } catch (Exception ignored) {}
    }

    private void loadPresetsFromFile() {
        savedPresets.clear();
        try {
            File file = new File(client.runDirectory, "item_presets_1.21.txt");
            if (file.exists()) for (String line : Files.readAllLines(file.toPath())) if (line.contains(":::")) savedPresets.add(line);
        } catch (Exception ignored) {}
    }

    private void loadSelectedPreset() {
        if (savedPresets.isEmpty() || client == null || client.world == null) return;
        try {
            pushUndo();
            String rawLine = savedPresets.get(currentPresetIndex);
            String[] parts = rawLine.split(":::", 2);
            ItemStack presetStack = ItemStack.EMPTY;
            if (parts.length >= 2) {
                NbtCompound compound = StringNbtReader.readCompound(parts[1]);
                presetStack = decodeStack(compound);
            }
            if (!presetStack.isEmpty()) {
                ItemEditorClient.giveCreativeStack(client, presetStack);
                if (client.player != null) client.player.sendMessage(Text.literal("§a✔ Пресет выдан!"), true);
                this.close();
            }
        } catch (Exception ignored) {}
    }

    private Text getPresetBtnText() {
        if (savedPresets.isEmpty()) return Text.literal("§7Нет пресетов");
        return Text.literal("Пресет: " + savedPresets.get(currentPresetIndex).split(":::")[0]);
    }

    private void clearAllWidgets() {
        generalWidgets.clear(); attributeWidgets.clear(); enchantmentWidgets.clear(); enchGridWidgets.clear();
        activeEnchWidgets.clear(); potionWidgets.clear(); activePotionWidgets.clear();
        loreWidgets.clear(); utilWidgets.clear(); nbtWidgets.clear(); presetWidgets.clear(); extraWidgets.clear();
    }

    private void addGeneral(ClickableWidget w) { generalWidgets.add(w); this.addDrawableChild(w); }
    private void addAttribute(ClickableWidget w) { attributeWidgets.add(w); this.addDrawableChild(w); }
    private void addEnchantment(ClickableWidget w) { enchantmentWidgets.add(w); this.addDrawableChild(w); }
    private void addPotion(ClickableWidget w) { potionWidgets.add(w); this.addDrawableChild(w); }
    private void addLore(ClickableWidget w) { loreWidgets.add(w); this.addDrawableChild(w); }
    private void addUtil(ClickableWidget w) { utilWidgets.add(w); this.addDrawableChild(w); }
    private void addNbt(ClickableWidget w) { nbtWidgets.add(w); this.addDrawableChild(w); }
    private void addPreset(ClickableWidget w) { presetWidgets.add(w); this.addDrawableChild(w); }
    private void addExtra(ClickableWidget w) { extraWidgets.add(w); this.addDrawableChild(w); }

    private void setTab(Tab tab) {
        this.currentTab = tab;
        for (ClickableWidget w : generalWidgets) w.visible = (tab == Tab.GENERAL);
        for (ClickableWidget w : attributeWidgets) w.visible = (tab == Tab.ATTRIBUTES);
        for (ClickableWidget w : enchantmentWidgets) w.visible = (tab == Tab.ENCHANTMENTS);
        for (ClickableWidget w : potionWidgets) w.visible = (tab == Tab.POTIONS);
        for (ClickableWidget w : loreWidgets) w.visible = (tab == Tab.LORE);
        for (ClickableWidget w : utilWidgets) w.visible = (tab == Tab.UTILS);
        for (ClickableWidget w : nbtWidgets) w.visible = (tab == Tab.NBT);
        for (ClickableWidget w : presetWidgets) w.visible = (tab == Tab.PRESETS);
        for (ClickableWidget w : extraWidgets) w.visible = (tab == Tab.EXTRA);
        if (effectDurationField != null && tab == Tab.POTIONS) effectDurationField.visible = !isPotionInfinite;
        if (tab == Tab.NBT) updateNbtField();
    }

    private void updateNbtField() {
        if (nbtCodeField == null || client == null || client.world == null) return;
        try {
            if (!isNbtDirty) {
                ItemStack stack = buildEditedStack();
                NbtCompound nbt = encodeStack(stack);
                updatingNbtField = true;
                nbtCodeField.setText(nbt.toString());
                updatingNbtField = false;
            }
        } catch (Exception e) { updatingNbtField = false; nbtCodeField.setText("§cОшибка генерации NBT"); }
    }

    private void updateEnchantmentFilter(String query) {
        filteredEnchantments.clear();
        String q = query.toLowerCase().trim();
        for (RegistryEntry<Enchantment> e : allEnchantments) {
            String localized = "";
            try { localized = e.value().description().getString().toLowerCase(); } catch (Exception ignored) {}
            Identifier id = e.getKey().map(k -> k.getValue()).orElse(null);
            String rawId = id != null ? id.getPath().toLowerCase() : "";
            if (q.isEmpty() || localized.contains(q) || rawId.contains(q)) filteredEnchantments.add(e);
        }
        enchPage = 0;
    }

    private Text getEffectBtnText() {
        if (allEffects.isEmpty()) return Text.literal("§cНет эффектов");
        try { return Text.literal("§f").append(allEffects.get(currentEffectIndex).value().getName()); }
        catch (Exception e) { return Text.literal("Эффект"); }
    }

    private Text getUnbreakableText() {
        return Text.literal("Нерушим: " + (this.isUnbreakable ? "§aДА" : "§cНЕТ"));
    }

    private Text getGlintText() {
        return Text.literal("Свечение: " + (this.forceGlint ? "§aВКЛ" : "§cВЫКЛ"));
    }

    private Text getHideFlagsText() {
        return Text.literal("Инфо: " + (this.hideFlags ? "§cСКРЫТО" : "§aВИДНО"));
    }

    private ItemStack buildEditedStack() {
        if (isNbtDirty && nbtCodeField != null && !nbtCodeField.getText().isEmpty() && client != null && client.world != null) {
            try {
                NbtCompound parsed = StringNbtReader.readCompound(nbtCodeField.getText());
                ItemStack fromNbt = decodeStack(parsed);
                if (!fromNbt.isEmpty()) return fromNbt;
            } catch (Exception ignored) {}
        }

        ItemStack newStack = this.previewStack.copy();
        newStack.setCount(this.forcedCount);

        String name = this.nameField.getText();
        if (!name.isEmpty()) newStack.set(DataComponentTypes.CUSTOM_NAME, GradientUtils.parseFormatting(name));
        else newStack.remove(DataComponentTypes.CUSTOM_NAME);

        saveCurrentLorePage();
        List<Text> lines = new ArrayList<>();
        for (String line : loreLines) if (!line.trim().isEmpty()) lines.add(GradientUtils.parseFormatting(line));
        if (!lines.isEmpty()) newStack.set(DataComponentTypes.LORE, new LoreComponent(lines));
        else newStack.remove(DataComponentTypes.LORE);

        try {
            String cmdText = modelDataField.getText().trim();
            if (!cmdText.isEmpty()) {
                int cmd = Integer.parseInt(cmdText);
                newStack.set(DataComponentTypes.CUSTOM_MODEL_DATA,
                    new CustomModelDataComponent(List.<Float>of(), List.<Boolean>of(), List.<String>of(), List.of(cmd)));
            }
        } catch (Exception ignored) {}

        if (this.isUnbreakable) newStack.set(DataComponentTypes.UNBREAKABLE, Unit.INSTANCE);
        else newStack.remove(DataComponentTypes.UNBREAKABLE);

        if (this.forceGlint) newStack.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        applyHideFlags(newStack, this.hideFlags);

        newStack.remove(DataComponentTypes.ENCHANTMENTS);
        newStack.remove(DataComponentTypes.STORED_ENCHANTMENTS);
        if (!pendingEnchantments.isEmpty()) {
            ItemEnchantmentsComponent.Builder enchBuilder = new ItemEnchantmentsComponent.Builder(ItemEnchantmentsComponent.DEFAULT);
            for (Map.Entry<RegistryEntry<Enchantment>, Integer> entry : pendingEnchantments.entrySet()) {
                enchBuilder.set(entry.getKey(), Math.max(1, Math.min(255, entry.getValue())));
            }
            ItemEnchantmentsComponent builtEnchants = enchBuilder.build();
            if (applyStoredEnchantments) newStack.set(DataComponentTypes.STORED_ENCHANTMENTS, builtEnchants);
            else newStack.set(DataComponentTypes.ENCHANTMENTS, builtEnchants);
        }

        if (client != null && client.world != null) {
            AttributeModifiersComponent.Builder attrBuilder = AttributeModifiersComponent.builder();
            var attrRegistry = client.world.getRegistryManager().getOrThrow(RegistryKeys.ATTRIBUTE);
            addAttribute(attrBuilder, attrRegistry, "attack_damage", damageField.getText(), "attack_damage");
            addAttribute(attrBuilder, attrRegistry, "attack_speed", attackSpeedField.getText(), "attack_speed");
            addAttribute(attrBuilder, attrRegistry, "max_health", healthField.getText(), "max_health");
            addAttribute(attrBuilder, attrRegistry, "movement_speed", speedField.getText(), "movement_speed");
            addAttribute(attrBuilder, attrRegistry, "armor", armorField.getText(), "armor");
            addAttribute(attrBuilder, attrRegistry, "armor_toughness", toughnessField.getText(), "armor_toughness");
            addAttribute(attrBuilder, attrRegistry, "attack_knockback", knockbackField.getText(), "knockback");
            addAttribute(attrBuilder, attrRegistry, "entity_interaction_range", reachField.getText(), "entity_reach");
            addAttribute(attrBuilder, attrRegistry, "block_interaction_range", blockReachField.getText(), "block_reach");
            addAttribute(attrBuilder, attrRegistry, "scale", scaleField.getText(), "scale");
            addAttribute(attrBuilder, attrRegistry, "step_height", stepHeightField.getText(), "step_height");
            addAttribute(attrBuilder, attrRegistry, "knockback_resistance", knockbackResField.getText(), "knockback_res");
            newStack.set(DataComponentTypes.ATTRIBUTE_MODIFIERS, attrBuilder.build());
        }

        if (!customPotionEffects.isEmpty()) {
            Optional<Integer> customColor = Optional.empty();
            String hex = potionColorField.getText().trim().replace("#", "");
            if (!hex.isEmpty()) try { customColor = Optional.of(Integer.parseInt(hex, 16)); } catch (Exception ignored) {}
            newStack.set(DataComponentTypes.POTION_CONTENTS, new PotionContentsComponent(Optional.empty(), customColor, customPotionEffects, Optional.empty()));
        }

        if (internalNameField != null) {
            String n = internalNameField.getText().trim();
            if (!n.isEmpty()) newStack.set(DataComponentTypes.ITEM_NAME, GradientUtils.parseFormatting(n));
            else newStack.remove(DataComponentTypes.ITEM_NAME);
        }

        if (maxDamageField != null) {
            try {
                int v = Integer.parseInt(maxDamageField.getText().trim());
                if (v > 0) newStack.set(DataComponentTypes.MAX_DAMAGE, v);
            } catch (Exception ignored) {}
        }

        if (cooldownField != null) {
            try {
                float v = Float.parseFloat(cooldownField.getText().trim().replace(",", "."));
                applyUseCooldown(newStack, v);
            } catch (Exception ignored) {}
        }

        if (enchantLevelField != null) {
            try {
                int v = Integer.parseInt(enchantLevelField.getText().trim());
                applyEnchantable(newStack, Math.max(0, v));
            } catch (Exception ignored) {}
        }

        if (repairableField != null) {
            String id = repairableField.getText().trim();
            if (!id.isEmpty()) applyRepairable(newStack, id);
        }

        return newStack;
    }

    private void applyChanges() {
        if (this.client == null) return;
        ItemStack result = buildEditedStack();
        ItemEditorClient.giveCreativeStack(this.client, result);
        if (this.client.getSoundManager() != null)
            this.client.getSoundManager().play(new PositionedSoundInstance(
                SoundEvents.BLOCK_ANVIL_USE, SoundCategory.MASTER, 1.0F, 1.0F,
                net.minecraft.util.math.random.Random.create(), BlockPos.ORIGIN));

        if (this.client.player != null) {
            int enchCount = pendingEnchantments.size();
            int attrCount = 0;
            if (parseStat(damageField.getText()) != 0) attrCount++;
            if (parseStat(attackSpeedField.getText()) != 0) attrCount++;
            if (parseStat(healthField.getText()) != 0) attrCount++;
            if (parseStat(speedField.getText()) != 0) attrCount++;
            if (parseStat(armorField.getText()) != 0) attrCount++;
            if (parseStat(toughnessField.getText()) != 0) attrCount++;
            if (parseStat(knockbackField.getText()) != 0) attrCount++;
            if (parseStat(reachField.getText()) != 0) attrCount++;
            if (parseStat(blockReachField.getText()) != 0) attrCount++;
            if (parseStat(scaleField.getText()) != 0) attrCount++;
            if (parseStat(stepHeightField.getText()) != 0) attrCount++;
            if (parseStat(knockbackResField.getText()) != 0) attrCount++;
            this.client.player.sendMessage(Text.literal("§a✔ Применено: §f" + result.getName().getString()
                    + " §7(чар: " + enchCount + ", атрибутов: " + attrCount + ")"), true);
        }
        this.close();
    }

    private void addAttribute(AttributeModifiersComponent.Builder builder,
                              net.minecraft.registry.Registry<EntityAttribute> attrRegistry,
                              String attrPath, String valStr, String name) {
        try {
            String clean = valStr.trim().replace("%", "").replace("+", "");
            double val = Double.parseDouble(clean);
            if (Double.isNaN(val) || Double.isInfinite(val)) return;
            if (val > 1000000) val = 1000000;
            if (val < -1000000) val = -1000000;
            if (val != 0) {
                RegistryEntry<EntityAttribute> attr = attrRegistry.getEntry(Identifier.ofVanilla(attrPath)).orElse(null);
                if (attr == null) return;
                EntityAttributeModifier.Operation op;
                double finalAmount;
                if (isPercentageMode || valStr.contains("%")) {
                    op = EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
                    finalAmount = val / 100.0;
                } else {
                    op = EntityAttributeModifier.Operation.ADD_VALUE;
                    finalAmount = val;
                }
                Identifier id = Identifier.ofVanilla("custom_" + name + "_" + UUID.randomUUID().toString().substring(0, 4));
                builder.add(attr, new EntityAttributeModifier(id, finalAmount, op), AttributeModifierSlot.ANY);
            }
        } catch (Exception ignored) {}
    }

    private int getDominantColor(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return currentTheme.glow;
        DyedColorComponent dye = stack.get(DataComponentTypes.DYED_COLOR);
        if (dye != null) return dye.rgb() | 0xFF000000;
        PotionContentsComponent potion = stack.get(DataComponentTypes.POTION_CONTENTS);
        if (potion != null && potion.customColor().isPresent()) return potion.customColor().get() | 0xFF000000;
        String id = Registries.ITEM.getId(stack.getItem()).getPath();
        if (id.contains("diamond")) return 0xFF00E5FF;
        if (id.contains("netherite")) return 0xFF4A3846;
        if (id.contains("gold")) return 0xFFFFD700;
        if (id.contains("iron")) return 0xFFC8C8C8;
        if (id.contains("emerald")) return 0xFF00FF66;
        if (id.contains("redstone")) return 0xFFFF3838;
        if (id.contains("lapis")) return 0xFF3855FF;
        if (id.contains("amethyst")) return 0xFF9966FF;
        if (id.contains("copper")) return 0xFFCC6633;
        return currentTheme.glow;
    }

    private int blendColor(int base, int overlay, float alpha) {
        int a = (int)(alpha * 255);
        int r1 = (base >> 16) & 0xFF, g1 = (base >> 8) & 0xFF, b1 = base & 0xFF;
        int r2 = (overlay >> 16) & 0xFF, g2 = (overlay >> 8) & 0xFF, b2 = overlay & 0xFF;
        int r = (r1 * (255 - a) + r2 * a) / 255;
        int g = (g1 * (255 - a) + g2 * a) / 255;
        int b = (b1 * (255 - a) + b2 * a) / 255;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private double parseStat(String s) {
        try { return Double.parseDouble(s.trim().replace("%", "")); }
        catch (Exception e) { return 0; }
    }

    private void drawBorder(DrawContext context, int x, int y, int w, int h, int color) {
        context.fill(x, y, x + w, y + 1, color);
        context.fill(x, y + h - 1, x + w, y + h, color);
        context.fill(x, y + 1, x + 1, y + h, color);
        context.fill(x + w - 1, y, x + w, y + h, color);
    }

    private void spawnParticles(int areaX, int areaY, int areaW, int areaH, int color) {
        long now = System.currentTimeMillis();
        if (now - lastParticleSpawn > 80) {
            lastParticleSpawn = now;
            for (int i = 0; i < 2; i++) {
                particles.add(new Particle(areaX, areaY, areaX + areaW, areaY + areaH, color));
            }
        }
        particles.removeIf(p -> !p.isAlive());
    }

    private void renderParticles(DrawContext context) {
        for (Particle p : particles) {
            p.update();
            int alpha = p.getAlpha();
            int colorWithAlpha = (alpha << 24) | (p.color & 0x00FFFFFF);
            int px = (int)p.x;
            int py = (int)p.y;
            int sz = (int)p.size;
            context.fill(px, py, px + sz, py + sz, colorWithAlpha);
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fillGradient(0, 0, this.width, this.height, 0x90101010, 0xB0101010);

        int startX = (this.width - W) / 2;
        int startY = (this.height - H) / 2;

        ItemStack currentRenderStack = buildEditedStack();
        int itemColor = getDominantColor(currentRenderStack);
        int dynamicBg = blendColor(currentTheme.bgCard, itemColor, 0.15f);
        int dynamicBorder = blendColor(currentTheme.border, itemColor, 0.4f);
        int dynamicGlow = blendColor(currentTheme.glow, itemColor, 0.5f);

        context.fill(startX, startY, startX + W, startY + H, dynamicBg);

        float time = (System.currentTimeMillis() % 3000L) / 3000.0F;
        int titleColor1 = currentTheme.accent;
        int titleColor2 = itemColor;
        int animatedTitleColor = blendColor(titleColor1, titleColor2, (float)(Math.sin(time * Math.PI * 2) * 0.5 + 0.5));

        context.drawCenteredTextWithShadow(textRenderer,
            Text.literal("★ INFINITY ITEM EDITOR ★").formatted(net.minecraft.util.Formatting.BOLD),
            startX + W / 2, startY + 5, animatedTitleColor | 0xFF000000);
        context.drawTextWithShadow(textRenderer, "§7v2 [MC 1.21.11]", startX + W - 155, startY + 7, 0xFF888888);

        context.fill(startX + 1, startY + 19, startX + W - 1, startY + 20, dynamicBorder);
        context.fill(startX + 1, startY + 42, startX + W - 1, startY + 43, dynamicBorder);

        int[] tabXPositions = { startX + 8, startX + 58, startX + 102, startX + 148, startX + 194, startX + 238, startX + 294, startX + 338, startX + 394 };
        int[] tabWidths = { 48, 42, 44, 44, 42, 54, 42, 54, 48 };
        int activeX = tabXPositions[currentTab.ordinal()];
        int activeW = tabWidths[currentTab.ordinal()];
        context.fill(activeX, startY + 40, activeX + activeW, startY + 42, dynamicGlow);

        int leftCardX = startX + 8; int leftCardY = startY + 47; int leftCardW = 338; int leftCardH = H - 55;
        context.fill(leftCardX, leftCardY, leftCardX + leftCardW, leftCardY + leftCardH, currentTheme.bgInner);
        drawBorder(context, leftCardX, leftCardY, leftCardW, leftCardH, dynamicBorder);

        int rightCardX = startX + 352; int rightCardY = startY + 47; int rightCardW = 140; int rightCardH = H - 55;
        context.fill(rightCardX, rightCardY, rightCardX + rightCardW, rightCardY + rightCardH, currentTheme.bgInner);
        drawBorder(context, rightCardX, rightCardY, rightCardW, rightCardH, dynamicBorder);

        spawnParticles(leftCardX + 2, leftCardY + 2, leftCardW - 4, leftCardH - 4, dynamicGlow);
        spawnParticles(rightCardX + 2, rightCardY + 2, rightCardW - 4, rightCardH - 4, dynamicGlow);
        renderParticles(context);

        int iconCenterX = rightCardX + (rightCardW / 2);
        int iconCenterY = rightCardY + 32;
        float pulse = (float) Math.sin(time * Math.PI * 2) * 0.5F + 0.5F;
        int alphaGlow = (int) (40 + pulse * 80) << 24;
        int auraColor = (itemColor & 0x00FFFFFF) | alphaGlow;

        context.fill(iconCenterX - 20, iconCenterY - 20, iconCenterX + 20, iconCenterY + 20, auraColor);
        drawBorder(context, iconCenterX - 21, iconCenterY - 21, 42, 42, dynamicGlow);
        context.drawItem(currentRenderStack, iconCenterX - 8, iconCenterY - 8);

        context.drawCenteredTextWithShadow(this.textRenderer, "§6ИНСПЕКТОР", iconCenterX, rightCardY + 5, 0xFFFFE066);

        int chartCenterX = iconCenterX;
        int chartCenterY = rightCardY + 90;
        int chartRadius = 26;

        double d_dmg = damageField != null ? parseStat(damageField.getText()) : 0;
        double d_def = armorField != null ? parseStat(armorField.getText()) : 0;
        double d_spd = speedField != null ? parseStat(speedField.getText()) : 0;
        double d_hp  = healthField != null ? parseStat(healthField.getText()) : 0;
        double d_kb  = knockbackField != null ? parseStat(knockbackField.getText()) : 0;
        double d_rch = reachField != null ? parseStat(reachField.getText()) : 0;

        double nDmg = Math.min(1.0, d_dmg / 100.0);
        double nDef = Math.min(1.0, d_def / 100.0);
        double nSpd = Math.min(1.0, d_spd / 50.0);
        double nHp  = Math.min(1.0, d_hp / 100.0);
        double nKb  = Math.min(1.0, d_kb / 50.0);
        double nRch = Math.min(1.0, d_rch / 20.0);

        context.fill(chartCenterX - chartRadius - 2, chartCenterY - chartRadius - 2, chartCenterX + chartRadius + 2, chartCenterY + chartRadius + 2, 0x44000000);
        String[] labels = {"DMG", "RCH", "SPD", "HP", "DEF", "KB"};
        double[] values = {nDmg, nRch, nSpd, nHp, nDef, nKb};

        for(int i=0; i<6; i++) {
            double rad = -Math.PI/2 + (i * Math.PI/3);
            double val = values[i];
            int vx = (int)(chartCenterX + Math.cos(rad) * chartRadius * val);
            int vy = (int)(chartCenterY + Math.sin(rad) * chartRadius * val);
            context.fill(vx-1, vy-1, vx+2, vy+2, dynamicGlow);
            int lx = (int)(chartCenterX + Math.cos(rad) * (chartRadius + 10));
            int ly = (int)(chartCenterY + Math.sin(rad) * (chartRadius + 10));
            context.drawCenteredTextWithShadow(this.textRenderer, labels[i], lx, ly-4, 0xFFAAAAAA);
        }

        for(int i=0; i<6; i++) {
            int next = (i+1)%6;
            double rad1 = -Math.PI/2 + (i * Math.PI/3);
            double rad2 = -Math.PI/2 + (next * Math.PI/3);
            int x1 = (int)(chartCenterX + Math.cos(rad1) * chartRadius * values[i]);
            int y1 = (int)(chartCenterY + Math.sin(rad1) * chartRadius * values[i]);
            int x2 = (int)(chartCenterX + Math.cos(rad2) * chartRadius * values[next]);
            int y2 = (int)(chartCenterY + Math.sin(rad2) * chartRadius * values[next]);
            int mx = (x1+x2)/2;
            int my = (y1+y2)/2;
            context.fill(mx, my, mx+1, my+1, dynamicGlow);
        }

        int leftX = startX + 16;
        int contentY = startY + 54;

        if (currentTab == Tab.ATTRIBUTES) {
            String u = isPercentageMode ? "%" : "";
            int rowStartY = contentY + 24;
            int c1Label = leftX;
            int c2Label = leftX + 170;
            context.drawTextWithShadow(this.textRenderer, "Урон (" + u + "):", c1Label, rowStartY + 2, 0xFFFFFFFF);
            context.drawTextWithShadow(this.textRenderer, "Скор.ат (" + u + "):", c1Label, rowStartY + 18, 0xFFFFFFFF);
            context.drawTextWithShadow(this.textRenderer, "ХП (" + u + "):", c1Label, rowStartY + 34, 0xFFFFFFFF);
            context.drawTextWithShadow(this.textRenderer, "Скор.бег (" + u + "):", c1Label, rowStartY + 50, 0xFFFFFFFF);
            context.drawTextWithShadow(this.textRenderer, "Броня (" + u + "):", c1Label, rowStartY + 66, 0xFFFFFFFF);
            context.drawTextWithShadow(this.textRenderer, "Стойкость (" + u + "):", c1Label, rowStartY + 82, 0xFFFFFFFF);

            context.drawTextWithShadow(this.textRenderer, "Отдача (" + u + "):", c2Label, rowStartY + 2, 0xFFFFFFFF);
            context.drawTextWithShadow(this.textRenderer, "Дальн.уд (" + u + "):", c2Label, rowStartY + 18, 0xFFFFE066);
            context.drawTextWithShadow(this.textRenderer, "Дальн.бл (" + u + "):", c2Label, rowStartY + 34, 0xFFFFE066);
            context.drawTextWithShadow(this.textRenderer, "Рост (" + u + "):", c2Label, rowStartY + 50, 0xFFFFD166);
            context.drawTextWithShadow(this.textRenderer, "Шаг (" + u + "):", c2Label, rowStartY + 66, 0xFF55FF55);
            context.drawTextWithShadow(this.textRenderer, "Сопр.отб (" + u + "):", c2Label, rowStartY + 82, 0xFFAAAAAA);
        } else if (currentTab == Tab.ENCHANTMENTS) {
            context.drawTextWithShadow(this.textRenderer, pendingEnchantments.isEmpty()
                    ? "§7Активные чары: §8пока нет"
                    : "§7Активные чары (клик — убрать):", leftX, contentY + 94, 0xFFAAAAAA);
        } else if (currentTab == Tab.POTIONS) {
            context.drawTextWithShadow(this.textRenderer, customPotionEffects.isEmpty()
                    ? "§7Эффекты: §8пока нет"
                    : "§7Эффекты (клик — убрать):", leftX, contentY + 130, 0xFFAAAAAA);
        } else if (currentTab == Tab.LORE) {
            int maxP = Math.max(1, (loreLines.size() + 4) / 5);
            context.drawTextWithShadow(this.textRenderer, "§7Страница: §e" + (lorePage + 1) + "§7/§e" + maxP, leftX, contentY + 150, 0xFFFFFFFF);
            int base = lorePage * 5;
            for (int i = 0; i < 5; i++) context.drawTextWithShadow(this.textRenderer, "§8" + (base + i + 1) + ".", leftX + 2, contentY + 25 + (i * 20), 0xFFAAAAAA);
        } else if (currentTab == Tab.NBT) {
            context.drawTextWithShadow(this.textRenderer, "§7Редактор SNBT (для профи)", leftX, contentY + 124, 0xFFAAAAAA);
        } else if (currentTab == Tab.EXTRA) {
            int helpX = leftX;
            int helpY = contentY + 102;
            context.drawTextWithShadow(this.textRenderer, "§7[?] ITEM_NAME — невидимое внутр. имя (для команд)", helpX, helpY, 0xFFCCCCCC);
            context.drawTextWithShadow(this.textRenderer, "§7[?] Прочность / КД(с) — MAX_DAMAGE и USE_COOLDOWN", helpX, helpY + 11, 0xFFCCCCCC);
            context.drawTextWithShadow(this.textRenderer, "§7[?] ENCHANTABLE / Режим — обычные чары или STORED (книга)", helpX, helpY + 22, 0xFFCCCCCC);
            context.drawTextWithShadow(this.textRenderer, "§7[?] Ремонт — ID предмета (напр. diamond, iron_ingot)", helpX, helpY + 33, 0xFFCCCCCC);
            context.drawTextWithShadow(this.textRenderer, "§7[?] Слот экипировки — шлем/нагрудь/ноги/ботинки/рука", helpX, helpY + 44, 0xFFCCCCCC);
            context.drawTextWithShadow(this.textRenderer, "§7[?] Шалкер — добавь предмет внутрь (макс. 27 слотов)", helpX, helpY + 55, 0xFFCCCCCC);
            context.drawTextWithShadow(this.textRenderer, "§c[!] Пустое поле + Уст/Сн = сброс компонента", helpX, helpY + 68, 0xFFFF8888);
        }

        context.drawTextWithShadow(this.textRenderer, "§8[X] Копировать | [Shift+X] Всё | [C] NBT | [Ctrl+Z] Отмена", startX + 10, startY + H - 5, 0xFF666666);

        super.render(context, mouseX, mouseY, delta);

        if (mouseX >= iconCenterX - 24 && mouseX <= iconCenterX + 24 && mouseY >= iconCenterY - 24 && mouseY <= iconCenterY + 24) {
            context.drawItemTooltip(this.textRenderer, currentRenderStack, mouseX, mouseY);
        }
    }
}
