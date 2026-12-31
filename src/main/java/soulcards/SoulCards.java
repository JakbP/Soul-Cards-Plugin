package soulcards;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;

public class SoulCards extends JavaPlugin implements Listener {

    private static final int MAX_LEVEL = 4;

    enum Card { DASH, GRAPPLE, WALL, FROST, PULSE, VANISH, STRENGTH, INFERNO, GRAVITY, MIRROR, THIEF, TIME, STORM, SPEED, BLOOD, TIDE, NATURE, ECHO, TITAN, HUNTER, JACK, GLASS, BERSERK, VOID }

    private final Map<UUID, List<Card>> hands = new HashMap<>();
    private final Map<UUID, Integer> selected = new HashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<String, Long> steals = new HashMap<>();
    private final Set<Block> walls = new HashSet<>();
    private final Map<Block, BlockData> nether = new HashMap<>();
    private NamespacedKey rerollKey;
    private NamespacedKey restoreKey;
    private NamespacedKey upgradeKey;
    private NamespacedKey swapKey;
    private NamespacedKey repairKey;
    private Rules rules;
    private final Map<UUID, Long> hudPause = new HashMap<>();
    private Altars altars;
    private Teams teams;
    private Bounty bounty;
    private NewCards newCards;
    private Cursed cursed;
    private NamespacedKey expandKey;
    private final Map<UUID, Long> lastCrouch = new HashMap<>();
    private final Map<UUID, Long> nextAbility = new HashMap<>();
    private final Map<UUID, Long> silenced = new HashMap<>();
    private final Map<UUID, Deque<Location>> history = new HashMap<>();
    private final Map<UUID, Long> mirrors = new HashMap<>();
    private final Map<UUID, Card> borrowed = new HashMap<>();
    private final Random random = new Random();
    private NamespacedKey deckKey;
    private File dataFile;
    private YamlConfiguration data;
    private File levelFile;
    private YamlConfiguration levels;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        deckKey = new NamespacedKey(this, "deck");
        rerollKey = new NamespacedKey(this, "reroller");
        ShapelessRecipe recipe = new ShapelessRecipe(rerollKey, reroller());
        recipe.addIngredient(Material.ENCHANTED_GOLDEN_APPLE);
        recipe.addIngredient(Material.OMINOUS_TRIAL_KEY);
        recipe.addIngredient(Material.NETHER_STAR);
        getServer().addRecipe(recipe);

        restoreKey = new NamespacedKey(this, "restorer");
        ShapelessRecipe restore = new ShapelessRecipe(restoreKey, restorer());
        restore.addIngredient(Material.PLAYER_HEAD);
        restore.addIngredient(Material.NETHER_STAR);
        restore.addIngredient(Material.ANCIENT_DEBRIS);
        getServer().addRecipe(restore);

        upgradeKey = new NamespacedKey(this, "upgrader");
        ShapedRecipe upgrade = new ShapedRecipe(upgradeKey, upgrader());
        upgrade.shape("PPP", "PHP", "PBP");
        upgrade.setIngredient('P', Material.PAPER);
        upgrade.setIngredient('H', Material.PLAYER_HEAD);
        upgrade.setIngredient('B', Material.BLAZE_POWDER);
        getServer().addRecipe(upgrade);

        swapKey = new NamespacedKey(this, "single_reroller");
        ShapedRecipe swap = new ShapedRecipe(swapKey, singleReroller());
        swap.shape("DAD", "AEA", "DAD");
        swap.setIngredient('D', Material.DIAMOND);
        swap.setIngredient('A', Material.AMETHYST_SHARD);
        swap.setIngredient('E', Material.ECHO_SHARD);
        getServer().addRecipe(swap);

        repairKey = new NamespacedKey(this, "repairer");
        ShapedRecipe repair = new ShapedRecipe(repairKey, repairer());
        repair.shape(" S ", "SWS", " S ");
        repair.setIngredient('S', Material.SOUL_SOIL);
        repair.setIngredient('W', Material.WITHER_SKELETON_SKULL);
        getServer().addRecipe(repair);
        expandKey = new NamespacedKey(this, "expander");
        ShapelessRecipe expand = new ShapelessRecipe(expandKey, expander());
        expand.addIngredient(4, Material.ANCIENT_DEBRIS);
        expand.addIngredient(Material.PLAYER_HEAD);
        getServer().addRecipe(expand);

        teams = new Teams(this);
        getServer().getPluginManager().registerEvents(teams, this);
        getCommand("teams").setExecutor(teams);
        cursed = new Cursed(this);
        getServer().getPluginManager().registerEvents(cursed, this);
        newCards = new NewCards(this);
        getServer().getPluginManager().registerEvents(newCards, this);
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        levelFile = new File(getDataFolder(), "levels.yml");
        levels = YamlConfiguration.loadConfiguration(levelFile);
        for (String id : data.getKeys(false)) {
            List<Card> hand = new ArrayList<>();
            for (String name : data.getStringList(id)) hand.add(Card.valueOf(name));
            hands.put(UUID.fromString(id), hand);
        }
        getServer().getPluginManager().registerEvents(this, this);
        rules = new Rules(this);
        getServer().getPluginManager().registerEvents(rules, this);
        altars = new Altars(this);
        getServer().getPluginManager().registerEvents(altars, this);
        getServer().getScheduler().runTaskTimer(this,
                () -> getServer().getOnlinePlayers().forEach(this::showHud), 20L, 5L);
        getServer().getScheduler().runTaskTimer(this, this::passives, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this,
                () -> getServer().getOnlinePlayers().forEach(this::dragonEgg), 20L, 5L);
        Extras extras = new Extras(this);
        getServer().getPluginManager().registerEvents(extras, this);
        getCommand("string").setExecutor(extras);
        getServer().getOnlinePlayers().forEach(this::setup);
        // Remembers roughly the last 5 seconds of positions for TIME
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(p -> {
            if (p.isDead()) return;
            Deque<Location> trail = history.computeIfAbsent(p.getUniqueId(), id -> new ArrayDeque<>());
            trail.addLast(p.getLocation());
            while (trail.size() > 12) trail.removeFirst();
        }), 0L, 20L);
        bounty = new Bounty(this, teams, rules);
        getServer().getPluginManager().registerEvents(bounty, this);
    }

    @Override
    public void onDisable() {
        if (altars != null) altars.refundAll();
        walls.forEach(b -> b.setType(Material.AIR));
        walls.clear();
        nether.forEach((b, old) -> b.setBlockData(old, false));
        nether.clear();
    }

    // ---------- cooldown display ----------

    private void flash(Player p, Component message) {
        hudPause.put(p.getUniqueId(), System.currentTimeMillis() + 1200);
        p.sendActionBar(message);
    }

    // Kept short: "1 ✔" means ready, "1 12" means 12 seconds left
    private Component timer(String label, String key) {
        long left = cooldowns.getOrDefault(key, 0L) - System.currentTimeMillis();
        return left > 0
                ? Component.text(label + " " + (left / 1000 + 1), NamedTextColor.RED)
                : Component.text(label + " ✔", NamedTextColor.GREEN);
    }

    private void showHud(Player p) {
        if (!isDeck(p.getInventory().getItemInMainHand())) return;
        if (hudPause.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis()) return;
        List<Card> h = usable(p);
        if (h.isEmpty()) return;
        Card card = h.get(selected.getOrDefault(p.getUniqueId(), 0) % h.size());
        String key = p.getUniqueId() + ":" + card;
        int level = level(p, card);
        Component gap = Component.text("  ");
        Component line = Component.text(card + " " + (isCracked(p, card) ? "✖" : level), textColour(card))
                .append(gap).append(timer("1", key));
        // Locked moves are left out until the card is high enough level
        if (level >= 2) line = line.append(gap).append(timer("2", key + ":2"));
        if (level >= MAX_LEVEL) {
            line = line.append(gap).append(charge(p) < chargeNeeded()
                    ? Component.text("★ " + charge(p) * 100 / chargeNeeded() + "%", NamedTextColor.YELLOW)
                    : timer("★", key + ":3"));
        }
        long combat = rules.combatSeconds(p);
        if (combat > 0) {
            line = line.append(gap).append(Component.text("⚔ " + combat, NamedTextColor.GOLD));
        }
        p.sendActionBar(line);
    }

    // ---------- data and deck item ----------

    private List<Card> hand(Player p) {
        return hands.computeIfAbsent(p.getUniqueId(), id -> {
            List<Card> all = dealable();
            Collections.shuffle(all);
            return new ArrayList<>(all.subList(0, 3));
        });
    }

    private void save() {
        hands.forEach((id, h) -> data.set(id.toString(), h.stream().map(Enum::name).toList()));
        try {
            data.save(dataFile);
            levels.save(levelFile);
        } catch (IOException e) {
            getLogger().severe("Could not save data.yml: " + e.getMessage());
        }
    }

    boolean isDeck(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(deckKey);
    }

    private void setup(Player p) {
        hand(p);
        save();
        p.discoverRecipe(rerollKey);
        p.discoverRecipe(restoreKey);
        p.discoverRecipe(upgradeKey);
        p.discoverRecipe(swapKey);
        p.discoverRecipe(repairKey);
        p.discoverRecipe(expandKey);
        for (ItemStack item : p.getInventory().getContents()) {
            if (isDeck(item)) {
                ItemMeta old = item.getItemMeta();
                old.setItemModel(new NamespacedKey(this, "soul_deck"));
                old.lore(deckLore());
                item.setItemMeta(old);
                return;
            }
        }
        ItemStack deck = new ItemStack(Material.PAPER);
        ItemMeta meta = deck.getItemMeta();
        meta.displayName(Component.text("Soul Deck", NamedTextColor.LIGHT_PURPLE));
        meta.lore(deckLore());
        meta.getPersistentDataContainer().set(deckKey, PersistentDataType.BYTE, (byte) 1);
        meta.setItemModel(new NamespacedKey(this, "soul_deck"));
        deck.setItemMeta(meta);
        if (!p.getInventory().addItem(deck).isEmpty()) {
            msg(p, "Your inventory is full. Make space and rejoin to get your deck.");
        }
    }

    private List<Component> deckLore() {
        return List.of(Component.text("Right-click: use card"),
                Component.text("Sneak + right-click: card menu"),
                Component.text("Level 2, swap hands key: second ability"),
                Component.text("Level 4, sneak + swap hands: special move"));
    }

    void msg(Player p, String text) {
        p.sendMessage(Component.text("[Soul] " + text, NamedTextColor.LIGHT_PURPLE));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { setup(e.getPlayer()); }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        getServer().getScheduler().runTask(this, () -> setup(e.getPlayer()));
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isDeck(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    // ---------- abilities ----------

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !e.getAction().isRightClick()) return;
        if (isReroller(e.getItem())) {
            e.setCancelled(true);
            reroll(e.getPlayer(), e.getItem());
            return;
        }
        if (has(e.getItem(), restoreKey)) {
            e.setCancelled(true);
            restore(e.getPlayer(), e.getItem());
            return;
        }
        if (has(e.getItem(), upgradeKey)) {
            e.setCancelled(true);
            upgradeCard(e.getPlayer(), e.getItem());
            return;
        }
        if (has(e.getItem(), swapKey)) {
            e.setCancelled(true);
            openMenu(e.getPlayer(), true);
            return;
        }
        if (has(e.getItem(), repairKey)) {
            e.setCancelled(true);
            repairCard(e.getPlayer(), e.getItem());
            return;
        }
        if (has(e.getItem(), expandKey)) {
            e.setCancelled(true);
            expandSlots(e.getPlayer(), e.getItem());
            return;
        }
        if (!isDeck(e.getItem())) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        List<Card> h = usable(p);
        if (h.isEmpty()) {
            msg(p, "You are blank. Get a kill, a trade or a Soul Reroller.");
            return;
        }
        int i = selected.getOrDefault(p.getUniqueId(), 0) % h.size();
        if (p.isSneaking() && isBedrock(p) && level(p, h.get(i)) >= MAX_LEVEL) {
            if (!isSilenced(p)) {
                rules.endProtectionIfNearPlayers(p);
                useSpecial(p, h.get(i));
            }
            return;
        }
        if (p.isSneaking()) {
            openMenu(p, false);
            return;
        }
        Card card = h.get(i);
        if (isSilenced(p)) return;
        rules.endProtectionIfNearPlayers(p);
        String key = p.getUniqueId() + ":" + card;
        long now = System.currentTimeMillis();
        long left = cooldowns.getOrDefault(key, 0L) - now;
        if (left > 0) {
            flash(p, Component.text(card + " ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
            return;
        }
        if (cast(p, card)) {
            startDelay(p);
            cooldowns.put(key, now + cooldownMillis(p, card, "cooldowns." + card.name().toLowerCase()));
            flash(p, Component.text("Used " + card, textColour(card)));
            effects(p, card);
            Vfx.cast(this, p, card);
        }
    }

    // ---------- menu ----------

    private static class Menu implements InventoryHolder {
        Inventory inventory;
        boolean reroll;
        boolean spinning;
        @Override
        public Inventory getInventory() { return inventory; }
    }

    Material icon(Card card) {
        return switch (card) {
            case DASH -> Material.FEATHER;
            case GRAPPLE -> Material.FISHING_ROD;
            case WALL -> Material.TINTED_GLASS;
            case FROST -> Material.SNOWBALL;
            case PULSE -> Material.HEART_OF_THE_SEA;
            case VANISH -> Material.ENDER_EYE;
            case STRENGTH -> Material.BLAZE_POWDER;
            case INFERNO -> Material.MAGMA_CREAM;
            case GRAVITY -> Material.ENDER_PEARL;
            case MIRROR -> Material.GLASS_PANE;
            case THIEF -> Material.TRIPWIRE_HOOK;
            case TIME -> Material.CLOCK;
            case STORM -> Material.LIGHTNING_ROD;
            case SPEED -> Material.SUGAR;
            case BLOOD -> Material.REDSTONE;
            case TIDE -> Material.NAUTILUS_SHELL;
            case NATURE -> Material.OAK_SAPLING;
            case ECHO -> Material.ECHO_SHARD;
            case TITAN -> Material.ANVIL;
            case HUNTER -> Material.BOW;
            case JACK -> Material.NETHER_STAR;
            case GLASS -> Material.GLASS;
            case BERSERK -> Material.IRON_AXE;
            case VOID -> Material.ENDER_EYE;
        };
    }

    private void openMenu(Player p, boolean reroll) {
        Menu menu = new Menu();
        menu.reroll = reroll;
        menu.inventory = getServer().createInventory(menu, 18,
                Component.text(reroll ? "Choose a card to reroll" : "Your Soul Cards"));
        List<Card> h = usable(p);
        for (int i = 0; i < h.size(); i++) {
            Card card = h.get(i);
            long left = cooldowns.getOrDefault(p.getUniqueId() + ":" + card, 0L) - System.currentTimeMillis();
            ItemStack item = new ItemStack(icon(card));
            ItemMeta meta = item.getItemMeta();
            meta.displayName(Component.text(card.name() + (isCracked(p, card) ? " (CRACKED)" : " (level " + level(p, card) + ")"), textColour(card)));
            meta.lore(List.of(left > 0
                    ? Component.text("Ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED)
                    : Component.text("Ready", NamedTextColor.GREEN),
                    Component.text("Passive: " + passiveText(card), NamedTextColor.GRAY)));
            meta.setEnchantmentGlintOverride(i == selected.getOrDefault(p.getUniqueId(), 0) % h.size());
            item.setItemMeta(meta);
            menu.inventory.setItem(i, item);
        }
        p.openInventory(menu.inventory);
        p.playSound(p, Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (menu.spinning || !(e.getWhoClicked() instanceof Player p)) return;
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= usable(p).size()) return;
        if (menu.reroll) {
            Card chosen = usable(p).get(slot);
            getServer().getScheduler().runTask(this, () -> {
                p.closeInventory();
                rerollOne(p, chosen);
            });
            return;
        }
        selected.put(p.getUniqueId(), slot);
        p.playSound(p, Sound.UI_BUTTON_CLICK, 1f, 1f);
        flash(p, Component.text("Selected: " + usable(p).get(slot), textColour(usable(p).get(slot))));
        getServer().getScheduler().runTask(this, () -> p.closeInventory());
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    // ---------- slot machine ----------

    // The result is already saved; this only reveals it, one card at a time
    private void spin(Player p, List<Card> result, List<Integer> rolling, String message) {
        Menu menu = new Menu();
        menu.spinning = true;
        menu.inventory = getServer().createInventory(menu, 18, Component.text("Rolling..."));
        int offset = result.size() < 9 ? (9 - result.size()) / 2 : 0;
        for (int i = 0; i < result.size(); i++) {
            menu.inventory.setItem(offset + i, face(result.get(i), false));
        }
        p.openInventory(menu.inventory);

        int[] frame = {0};
        getServer().getScheduler().runTaskTimer(this, task -> {
            // Closing the screen skips the animation
            if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder() != menu) {
                task.cancel();
                msg(p, message);
                return;
            }
            int now = frame[0]++;
            boolean done = true;
            for (int k = 0; k < rolling.size(); k++) {
                int i = rolling.get(k);
                int stop = 12 + 7 * k;
                if (now < stop) {
                    Card shown = Card.values()[random.nextInt(Card.values().length)];
                    menu.inventory.setItem(offset + i, face(shown, false));
                    done = false;
                } else if (now == stop) {
                    menu.inventory.setItem(offset + i, face(result.get(i), true));
                    p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1f + 0.1f * k);
                }
            }
            if (!done) {
                p.playSound(p, Sound.UI_BUTTON_CLICK, 0.4f, 1.6f);
                return;
            }
            task.cancel();
            p.playSound(p, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
            msg(p, message);
        }, 0L, 2L);
    }

    private ItemStack face(Card card, boolean landed) {
        ItemStack item = new ItemStack(icon(card));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(card.name(), textColour(card)));
        meta.setEnchantmentGlintOverride(landed);
        item.setItemMeta(meta);
        return item;
    }

    // ---------- particles and sounds ----------

    private void effects(Player p, Card card) {
        World w = p.getWorld();
        Location at = p.getLocation().add(0, 1, 0);
        switch (card) {
            case DASH -> burst(w, at, card, 40, Sound.ENTITY_ENDER_DRAGON_FLAP);
            case GRAPPLE -> burst(w, at, card, 40, Sound.ENTITY_FISHING_BOBBER_RETRIEVE);
            case WALL -> burst(w, at, card, 40, Sound.BLOCK_GLASS_PLACE);
            case FROST -> {
                ring(w, at, card);
                w.playSound(at, Sound.BLOCK_GLASS_BREAK, 1f, 0.6f);
            }
            case PULSE -> {
                ring(w, at, card);
                w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.4f);
            }
            case VANISH -> burst(w, at, card, 60, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE);
            case STRENGTH -> burst(w, at, card, 60, Sound.ENTITY_RAVAGER_ROAR);
            case INFERNO -> burst(w, at, card, 80, Sound.ITEM_FIRECHARGE_USE);
            case GRAVITY -> burst(w, at, card, 120, Sound.ENTITY_ENDERMAN_TELEPORT);
            case MIRROR -> burst(w, at, card, 40, Sound.BLOCK_AMETHYST_BLOCK_CHIME);
            case THIEF -> burst(w, at, card, 40, Sound.ENTITY_ITEM_PICKUP);
            case TIME -> burst(w, at, card, 60, Sound.BLOCK_BEACON_DEACTIVATE);
            case SPEED -> burst(w, at, card, 60, Sound.ENTITY_BREEZE_WIND_BURST);
            case BLOOD, TIDE, NATURE, ECHO, TITAN, HUNTER, JACK, GLASS, BERSERK, VOID ->
                    burst(w, at, card, 60, Sound.ENTITY_EVOKER_CAST_SPELL);
            case STORM -> burst(w, at, card, 60, Sound.ENTITY_LIGHTNING_BOLT_THUNDER);
        }
    }

    private void burst(World w, Location at, Card card, int count, Sound sound) {
        w.spawnParticle(Particle.DUST, at, count, 0.4, 0.6, 0.4, 0,
                new Particle.DustOptions(Vfx.colour(card), 1.5f));
        w.playSound(at, sound, 1f, 1f);
    }

    // Circle matching the 6 block ability radius
    private void ring(World w, Location centre, Card card) {
        Particle.DustOptions dust = new Particle.DustOptions(Vfx.colour(card), 1.5f);
        for (int degrees = 0; degrees < 360; degrees += 8) {
            double r = Math.toRadians(degrees);
            w.spawnParticle(Particle.DUST, centre.clone().add(Math.cos(r) * 6, 0, Math.sin(r) * 6),
                    2, 0, 0, 0, 0, dust);
        }
    }

    private TextColor textColour(Card card) {
        // VANISH's smoke grey is too dark to read
        return TextColor.color(card == Card.VANISH ? 0x9A9AAD : Vfx.colour(card).asRGB());
    }

    private boolean cast(Player p, Card card) {
        int extra = level(p, card) - 1;
        switch (card) {
            case DASH -> p.setVelocity(p.getLocation().getDirection().multiply(1.6 + 0.3 * extra).setY(0.3));
            case GRAPPLE -> {
                Block target = p.getTargetBlockExact(30 + 10 * extra);
                if (target == null) {
                    msg(p, "Nothing in range to grapple.");
                    return false;
                }
                Vector pull = target.getLocation().add(0.5, 1, 0.5).toVector()
                        .subtract(p.getLocation().toVector());
                p.setVelocity(pull.normalize().multiply(1.8 + 0.2 * extra).add(new Vector(0, 0.3, 0)));
            }
            case WALL -> {
                Vector forward = p.getLocation().getDirection().setY(0);
                if (forward.lengthSquared() < 0.01) return false;
                forward.normalize();
                Vector side = new Vector(-forward.getZ(), 0, forward.getX());
                List<Block> placed = new ArrayList<>();
                for (int x = -1; x <= 1; x++) {
                    for (int y = 0; y < 3; y++) {
                        Block b = p.getLocation().add(forward.clone().multiply(2))
                                .add(side.clone().multiply(x)).add(0, y, 0).getBlock();
                        if (b.getType().isAir()) {
                            b.setType(Material.TINTED_GLASS);
                            placed.add(b);
                            walls.add(b);
                        }
                    }
                }
                if (placed.isEmpty()) return false;
                getServer().getScheduler().runTaskLater(this, () -> placed.forEach(b -> {
                    if (walls.remove(b)) b.setType(Material.AIR);
                }), 100L + 60L * extra);
            }
            case FROST -> nearby(p).forEach(t ->
                    t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80 + 40 * extra, 2)));
            case PULSE -> nearby(p).forEach(t -> {
                Vector away = t.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
                if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
                t.setVelocity(away.normalize().multiply(1.4 + 0.4 * extra).setY(0.5));
            });
            case VANISH -> p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 100 + 60 * extra, 0));
            case STRENGTH -> p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 300 + 100 * extra / 3, 1));
            case INFERNO -> {
                flameLance(p, extra);
                netherfy(p);
            }
            case MIRROR -> mirrors.put(p.getUniqueId(), System.currentTimeMillis() + 5000 + 2000L * extra);
            case THIEF -> { return borrow(p); }
            case TIME -> { return rewind(p); }
            case STORM -> { return storm(p); }
            case GRAVITY -> pull(p, 10 + 3 * extra);
            case SPEED -> { return blitz(p, 14 + 2 * extra); }
            case BLOOD, TIDE, NATURE, ECHO, TITAN, HUNTER -> { return newCards.primary(p, card, extra); }
            case GLASS, BERSERK, VOID -> { return cursed.primary(p, card); }
            case JACK -> { return jackMove(p, false); }
        }
        return true;
    }

    // ---------- secondary abilities (swap hands key) ----------

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if (!isDeck(p.getInventory().getItemInMainHand())) return;
        e.setCancelled(true);
        List<Card> h = usable(p);
        if (h.isEmpty()) return;
        Card card = h.get(selected.getOrDefault(p.getUniqueId(), 0) % h.size());
        if (level(p, card) < 2) {
            flash(p, Component.text("Second ability unlocks at level 2", NamedTextColor.RED));
            return;
        }
        if (isSilenced(p)) return;
        rules.endProtectionIfNearPlayers(p);
        if (p.isSneaking() && level(p, card) >= MAX_LEVEL) {
            useSpecial(p, card);
            return;
        }
        useSecondary(p, card);
    }

    // Floodgate gives Bedrock players UUIDs that start with zeros
    private boolean isBedrock(Player p) {
        return p.getUniqueId().getMostSignificantBits() == 0L;
    }

    // Bedrock only: crouch twice quickly while holding the deck
    @EventHandler
    public void onDoubleCrouch(PlayerToggleSneakEvent e) {
        Player p = e.getPlayer();
        if (!e.isSneaking() || !isBedrock(p) || !isDeck(p.getInventory().getItemInMainHand())) return;
        long now = System.currentTimeMillis();
        Long previous = lastCrouch.put(p.getUniqueId(), now);
        if (previous == null || now - previous > 600) return;
        lastCrouch.remove(p.getUniqueId());
        List<Card> h = usable(p);
        if (h.isEmpty()) return;
        Card card = h.get(selected.getOrDefault(p.getUniqueId(), 0) % h.size());
        if (level(p, card) < 2) {
            flash(p, Component.text("Second ability unlocks at level 2", NamedTextColor.RED));
            return;
        }
        if (isSilenced(p)) return;
        rules.endProtectionIfNearPlayers(p);
        useSecondary(p, card);
    }

    private void useSecondary(Player p, Card card) {
        String key = p.getUniqueId() + ":" + card + ":2";
        long now = System.currentTimeMillis();
        long left = cooldowns.getOrDefault(key, 0L) - now;
        if (left > 0) {
            flash(p, Component.text("Second ability ready in " + (left / 1000 + 1) + "s",
                    NamedTextColor.RED));
            return;
        }
        if (!secondary(p, card)) return;
        startDelay(p);
        cooldowns.put(key, now + cooldownMillis(p, card, "secondary-cooldown"));
        burst(p.getWorld(), p.getLocation().add(0, 1, 0), card, 40, Sound.ENTITY_EVOKER_CAST_SPELL);
        Vfx.spiral(this, p, card);
        flash(p, Component.text("Used " + card + " second ability", textColour(card)));
    }

    private boolean secondary(Player p, Card card) {
        switch (card) {
            case DASH -> p.setVelocity(p.getVelocity().setY(1.3));
            case GRAPPLE -> {
                LivingEntity t = aimed(p);
                if (t == null) return false;
                Vector in = p.getLocation().toVector().subtract(t.getLocation().toVector());
                t.setVelocity(in.normalize().multiply(1.6).setY(0.4));
            }
            case WALL -> platform(p);
            case FROST -> {
                LivingEntity t = aimed(p);
                if (t == null) return false;
                t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 4));
                t.setFreezeTicks(t.getMaxFreezeTicks());
            }
            case PULSE -> nearby(p).forEach(t -> t.setVelocity(new Vector(0, 1.2, 0)));
            case VANISH -> {
                LivingEntity t = aimed(p);
                if (t == null) return false;
                Location behind = t.getLocation().subtract(t.getLocation().getDirection().setY(0).multiply(1.5));
                boolean clear = behind.getBlock().isPassable() && behind.clone().add(0, 1, 0).getBlock().isPassable();
                p.teleport(clear ? behind : t.getLocation());
            }
            case STRENGTH -> nearby(p).forEach(t ->
                    t.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 120, 0)));
            case INFERNO -> nearby(p).forEach(t -> {
                strike(t, 4, p);
                t.setFireTicks(100);
            });
            case GRAVITY -> {
                for (Entity t : p.getNearbyEntities(10, 10, 10)) {
                    if (t instanceof ArmorStand || t instanceof Hanging || t instanceof Display
                            || t instanceof AbstractVillager || teams.same(p, t)) continue;
                    Vector away = t.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
                    if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
                    t.setVelocity(away.normalize().multiply(1.4).setY(0.4));
                }
            }
            case MIRROR -> p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 120, 0));
            case THIEF -> {
                LivingEntity t = aimed(p);
                if (t == null) return false;
                if (t instanceof Player other) msg(p, other.getName() + " holds " + hand(other));
                t.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 200, 0));
            }
            case TIME -> p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 100, 2));
            case SPEED -> {
                buff(p, PotionEffectType.JUMP_BOOST, 160, 1);
                buff(p, PotionEffectType.HASTE, 160, 1);
            }
            case BLOOD, TIDE, NATURE, ECHO, TITAN, HUNTER -> { return newCards.secondary(p, card); }
            case GLASS, BERSERK, VOID -> { return cursed.secondary(p, card); }
            case JACK -> { return jackMove(p, true); }
            case STORM -> nearby(p).forEach(t -> {
                t.getWorld().strikeLightningEffect(t.getLocation());
                strike(t, 4, p);
            });
        }
        return true;
    }

    // ---------- level 4 special moves ----------

    private void startDelay(Player p) {
        nextAbility.put(p.getUniqueId(), System.currentTimeMillis() + 3000);
    }

    // Also covers the shared delay between any two abilities
    private boolean isSilenced(Player p) {
        long wait = nextAbility.getOrDefault(p.getUniqueId(), 0L) - System.currentTimeMillis();
        if (wait > 0) {
            flash(p, Component.text("Wait " + (wait / 1000 + 1) + "s before another ability",
                    NamedTextColor.RED));
            return true;
        }
        if (silenced.getOrDefault(p.getUniqueId(), 0L) < System.currentTimeMillis()) return false;
        flash(p, Component.text("Your cards are silenced!", NamedTextColor.RED));
        return true;
    }

    private void useSpecial(Player p, Card card) {
        String key = p.getUniqueId() + ":" + card + ":3";
        long now = System.currentTimeMillis();
        long left = cooldowns.getOrDefault(key, 0L) - now;
        if (left > 0) {
            flash(p, Component.text("Special move ready in " + (left / 1000 + 1) + "s",
                    NamedTextColor.RED));
            return;
        }
        if (charge(p) < chargeNeeded()) {
            flash(p, Component.text("Ultimate " + charge(p) * 100 / chargeNeeded()
                    + "% charged: hit players or kill mobs", NamedTextColor.RED));
            return;
        }
        if (card == Card.JACK) {
            openJackMenu(p);
            return;
        }
        if (!special(p, card)) return;
        ultCharge.remove(p.getUniqueId());
        startDelay(p);
        cooldowns.put(key, now + getConfig().getLong("special-cooldown") * 1000);
        burst(p.getWorld(), p.getLocation().add(0, 1, 0), card, 100, Sound.ENTITY_WITHER_SPAWN);
        Vfx.special(this, p, card);
        flash(p, Component.text("SPECIAL: " + card, textColour(card)));
    }

    private boolean special(Player p, Card card) {
        switch (card) {
            case DASH -> {
                Vector look = p.getLocation().getDirection();
                Set<LivingEntity> path = new HashSet<>();
                for (int i = 1; i <= 8; i++) {
                    Location point = p.getLocation().add(look.clone().multiply(i));
                    for (Entity t : p.getWorld().getNearbyEntities(point, 1.5, 1.5, 1.5)) {
                        if (t != p && isTarget(t, p)) path.add((LivingEntity) t);
                    }
                }
                path.forEach(t -> strike(t, 6, p));
                p.setVelocity(look.clone().multiply(2.8));
            }
            case GRAPPLE -> within(p, 12).forEach(t -> t.setVelocity(p.getLocation().toVector()
                    .subtract(t.getLocation().toVector()).normalize().multiply(1.8).setY(0.4)));
            case WALL -> {
                LivingEntity t = aimed(p);
                if (t == null) return false;
                prison(t.getLocation());
            }
            case FROST -> within(p, 10).forEach(t -> {
                t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 4));
                t.setFreezeTicks(t.getMaxFreezeTicks());
                strike(t, 4, p);
            });
            case PULSE -> within(p, 7).forEach(t -> {
                strike(t, 8, p);
                t.setVelocity(new Vector(0, 1.4, 0));
            });
            case VANISH -> {
                buff(p, PotionEffectType.INVISIBILITY, 160, 0);
                buff(p, PotionEffectType.SPEED, 160, 2);
                buff(p, PotionEffectType.RESISTANCE, 160, 0);
            }
            case STRENGTH -> {
                buff(p, PotionEffectType.STRENGTH, 160, 2);
                buff(p, PotionEffectType.SPEED, 160, 1);
                buff(p, PotionEffectType.RESISTANCE, 160, 0);
                buff(p, PotionEffectType.REGENERATION, 160, 1);
            }
            case INFERNO -> within(p, 8).forEach(t -> {
                strike(t, 6, p);
                t.setFireTicks(160);
                t.setVelocity(new Vector(0, 0.8, 0));
            });
            case GRAVITY -> blackHole(p);
            case SPEED -> overdrive(p);
            case BLOOD, TIDE, NATURE, ECHO, TITAN, HUNTER -> { return newCards.special(p, card); }
            case GLASS, BERSERK, VOID -> { return cursed.special(p, card); }
            case MIRROR -> buff(p, PotionEffectType.ABSORPTION, 200, 3);
            case THIEF -> {
                LivingEntity t = aimed(p);
                if (t == null) return false;
                if (t instanceof Player other) {
                    silenced.put(other.getUniqueId(), System.currentTimeMillis() + 10000);
                    msg(other, p.getName() + " silenced your cards for 10 seconds.");
                } else {
                    buff(t, PotionEffectType.WEAKNESS, 200, 1);
                }
            }
            case TIME -> within(p, 8).forEach(t -> {
                buff(t, PotionEffectType.SLOWNESS, 60, 6);
                buff(t, PotionEffectType.WEAKNESS, 60, 1);
                buff(t, PotionEffectType.MINING_FATIGUE, 60, 2);
            });
            case STORM -> {
                for (int wave = 0; wave < 3; wave++) {
                    getServer().getScheduler().runTaskLater(this, () -> {
                        if (!p.isOnline() || p.isDead()) return;
                        within(p, 10).forEach(t -> {
                            t.getWorld().strikeLightningEffect(t.getLocation());
                            strike(t, 5, p);
                        });
                    }, wave * 20L);
                }
            }
        }
        return true;
    }

    // SPEED first move: rush to the enemy you are looking at and hit them
    private boolean blitz(Player p, int range) {
        if (!(p.getTargetEntity(range) instanceof LivingEntity t) || !isTarget(t, p)) {
            msg(p, "Look at a player or mob within " + range + " blocks.");
            return false;
        }
        Location from = p.getLocation();
        Vector gap = t.getLocation().toVector().subtract(from.toVector());
        Vector back = gap.clone().setY(0);
        if (back.lengthSquared() > 0.01) back.normalize().multiply(1.5);
        Location to = t.getLocation().subtract(back).setDirection(from.getDirection());
        if (!to.getBlock().isPassable() || !to.clone().add(0, 1, 0).getBlock().isPassable()) {
            to = t.getLocation().setDirection(from.getDirection());
        }
        Particle.DustOptions dust = new Particle.DustOptions(Vfx.colour(Card.SPEED), 1.5f);
        double length = from.distance(to);
        Vector line = to.toVector().subtract(from.toVector());
        for (double d = 0; d < length; d += 0.5) {
            p.getWorld().spawnParticle(Particle.DUST,
                    from.clone().add(line.clone().multiply(d / length)).add(0, 1, 0), 4, 0.15, 0.3, 0.15, 0, dust);
        }
        p.teleport(to);
        strike(t, 4, p);
        t.setVelocity(new Vector(0, 0.6, 0));
        return true;
    }

    // SPEED ultimate: Speed IV for 10s, and anyone you run past is hit once
    private void overdrive(Player p) {
        buff(p, PotionEffectType.SPEED, 200, 3);
        Set<LivingEntity> hit = new HashSet<>();
        int[] step = {0};
        getServer().getScheduler().runTaskTimer(this, task -> {
            if (step[0]++ >= 100 || !p.isOnline() || p.isDead()) {
                task.cancel();
                return;
            }
            p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 0.8, 0), 10, 0.25, 0.5, 0.25, 0,
                    new Particle.DustOptions(Vfx.colour(Card.SPEED), 1.5f));
            for (LivingEntity t : within(p, 2)) {
                if (!hit.add(t)) continue;
                strike(t, 4, p);
                buff(t, PotionEffectType.SLOWNESS, 60, 1);
                p.getWorld().playSound(t.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.5f);
            }
        }, 0L, 2L);
    }

    // ---------- passives (from the equipped card) ----------

    Card equipped(Player p) {
        List<Card> h = usable(p);
        if (h.isEmpty()) return null;
        Card card = h.get(selected.getOrDefault(p.getUniqueId(), 0) % h.size());
        return card == Card.JACK ? jackPassive(p) : card;
    }

    private String passiveText(Card card) {
        return switch (card) {
            case DASH -> "15% chance to dodge a melee hit";
            case GRAPPLE -> "No fall damage";
            case WALL -> "25% less projectile damage";
            case FROST -> "Water freezes under your feet";
            case PULSE -> "Water Breathing";
            case VANISH -> "Mobs ignore you while sneaking";
            case STRENGTH -> "+1 melee damage";
            case INFERNO -> "Fire Resistance";
            case GRAVITY -> "Slow Falling while sneaking";
            case MIRROR -> "Attackers take half a heart back";
            case THIEF -> "Night Vision";
            case TIME -> "Haste I";
            case STORM -> "Every 5th melee hit does +1 heart";
            case SPEED -> "Sprint without being hit to build up to Speed III";
            case BLOOD -> "Every 4th melee hit heals half a heart";
            case TIDE -> "Swim much faster";
            case NATURE -> "Regenerate while standing on grass";
            case ECHO -> "Nearby sneaking players glow";
            case TITAN -> "Take much less knockback";
            case HUNTER -> "Players you shoot glow";
            case JACK -> "A random card's passive, changing every minute";
            case GLASS -> "CURSED: deal and take 30% more damage";
            case BERSERK -> "CURSED: Strength at low health, but food won't heal you";
            case VOID -> "CURSED: Speed II, but 3 fewer hearts";
        };
    }

    private void passives() {
        for (Player p : getServer().getOnlinePlayers()) {
            Card card = p.isDead() ? null : equipped(p);
            newCards.passive(p, card);
            cursed.passive(p, card);
            if (card != Card.SPEED || !p.isSprinting()) running.remove(p.getUniqueId());
            if (card == null) continue;
            switch (card) {
                case PULSE -> passive(p, PotionEffectType.WATER_BREATHING, 40);
                case INFERNO -> passive(p, PotionEffectType.FIRE_RESISTANCE, 40);
                case GRAVITY -> {
                    if (p.isSneaking()) passive(p, PotionEffectType.SLOW_FALLING, 30);
                }
                case THIEF -> passive(p, PotionEffectType.NIGHT_VISION, 300);
                case TIME -> passive(p, PotionEffectType.HASTE, 40);
                case SPEED -> momentum(p);
                default -> { }
            }
        }
    }

    private void passive(Player p, PotionEffectType type, int ticks) {
        p.addPotionEffect(new PotionEffect(type, ticks, 0, true, false, true));
    }

    private final Map<UUID, Integer> stormHits = new HashMap<>();

    @EventHandler(ignoreCancelled = true)
    public void onPassiveDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Card card = equipped(p);
        if (card == Card.GRAPPLE && e.getCause() == EntityDamageEvent.DamageCause.FALL) e.setCancelled(true);
        if (card == Card.WALL && e.getCause() == EntityDamageEvent.DamageCause.PROJECTILE) {
            e.setDamage(e.getDamage() * 0.75);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onPassiveMelee(EntityDamageByEntityEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (!(e.getDamager() instanceof LivingEntity attacker)) return;
        if (e.getEntity() == striking) return; // card moves are not melee hits
        if (e.getEntity() instanceof Player dodger && equipped(dodger) == Card.DASH && random.nextInt(100) < 15) {
            e.setCancelled(true);
            burst(dodger.getWorld(), dodger.getLocation().add(0, 1, 0), Card.DASH, 20,
                    Sound.ENTITY_PLAYER_ATTACK_NODAMAGE);
            flash(dodger, Component.text("Dodged!", textColour(Card.DASH)));
            return;
        }
        if (attacker instanceof Player p) {
            Card card = equipped(p);
            if (card == Card.STRENGTH) e.setDamage(e.getDamage() + 1);
            if (card == Card.STORM && stormHits.merge(p.getUniqueId(), 1, Integer::sum) % 5 == 0) {
                e.setDamage(e.getDamage() + 2);
                e.getEntity().getWorld().strikeLightningEffect(e.getEntity().getLocation());
            }
        }
        if (e.getEntity() instanceof Player victim) {
            Card card = equipped(victim);
            if (card == Card.MIRROR) getServer().getScheduler().runTask(this, () -> attacker.damage(1));
        }
    }

    // SPEED: seconds spent sprinting without being hit
    private final Map<UUID, Integer> running = new HashMap<>();

    // Speed I after 3 seconds, II after 8, III after 15
    private void momentum(Player p) {
        if (!p.isSprinting()) return;
        int seconds = running.merge(p.getUniqueId(), 1, Integer::sum);
        if (seconds < 3) return;
        int amplifier = seconds >= 15 ? 2 : seconds >= 8 ? 1 : 0;
        p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, amplifier, true, false, true));
        if (seconds == 3 || seconds == 8 || seconds == 15) {
            flash(p, Component.text("Momentum " + "I".repeat(amplifier + 1), textColour(Card.SPEED)));
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, 0.6f, 1f + 0.4f * amplifier);
        }
    }

    // Any hit from a player or mob resets the build-up
    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onMomentumLost(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p) || running.remove(p.getUniqueId()) == null) return;
        PotionEffect speed = p.getPotionEffect(PotionEffectType.SPEED);
        // Only removes the passive's own effect, not speed from a move or potion
        if (speed != null && speed.isAmbient() && !speed.hasParticles()) {
            p.removePotionEffect(PotionEffectType.SPEED);
        }
    }

    // FROST: water freezes into melting ice around your feet
    @EventHandler(ignoreCancelled = true)
    public void onFrostWalk(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!e.hasChangedBlock() || p.isInWater() || p.isFlying() || p.isGliding()
                || p.isInsideVehicle() || equipped(p) != Card.FROST) return;
        Block below = e.getTo().getBlock().getRelative(0, -1, 0);
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                if (x * x + z * z > 5) continue;
                Block b = below.getRelative(x, 0, z);
                if (b.getType() == Material.WATER && b.getRelative(0, 1, 0).getType().isAir()
                        && b.getBlockData() instanceof org.bukkit.block.data.Levelled water
                        && water.getLevel() == 0) {
                    b.setType(Material.FROSTED_ICE);
                }
            }
        }
    }

    // INFERNO: a jet of fire that burns everything in a line, stopped by walls
    private void flameLance(Player p, int extra) {
        Vector look = p.getEyeLocation().getDirection();
        Particle.DustOptions dust = new Particle.DustOptions(Vfx.colour(Card.INFERNO), 1.8f);
        Set<LivingEntity> hit = new HashSet<>();
        for (int i = 1; i <= 12 + 2 * extra; i++) {
            Location point = p.getEyeLocation().add(look.clone().multiply(i));
            if (!point.getBlock().isPassable()) break;
            p.getWorld().spawnParticle(Particle.DUST, point, 12, 0.3, 0.3, 0.3, 0, dust);
            p.getWorld().spawnParticle(Particle.FLAME, point, 4, 0.2, 0.2, 0.2, 0.02);
            for (Entity t : p.getWorld().getNearbyEntities(point, 1.2, 1.2, 1.2)) {
                if (t != p && isTarget(t, p) && hit.add((LivingEntity) t)) {
                    strike((LivingEntity) t, 5 + extra, p);
                    t.setFireTicks(80);
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMobTarget(EntityTargetLivingEntityEvent e) {
        if (e.getTarget() instanceof Player p && p.isSneaking() && equipped(p) == Card.VANISH) e.setCancelled(true);
    }

    // ---------- card damage ----------

    private static final double MIN_DAMAGE = 4; // 2 hearts
    private LivingEntity striking;

    boolean isCardHit(Entity target) {
        return target == striking;
    }

    void strike(LivingEntity target, double amount, Player source) {
        striking = target;
        target.setNoDamageTicks(0); // a recent hit must not swallow this one
        target.damage(amount, source);
        striking = null;
    }

    // Raises the raw damage until at least 2 hearts get through armour and enchantments
    @SuppressWarnings("deprecation")
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void onCardDamage(EntityDamageByEntityEvent e) {
        if (e.getEntity() != striking) return;
        striking = null;
        // A raised shield still blocks
        if (e.getDamage(EntityDamageEvent.DamageModifier.BLOCKING) < 0) return;
        // Absorption hearts count towards the 2 hearts
        while (e.getFinalDamage() - e.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION) < MIN_DAMAGE
                && e.getDamage() < 100) {
            e.setDamage(e.getDamage() + 0.5);
        }
    }

    private void buff(LivingEntity t, PotionEffectType type, int ticks, int amplifier) {
        t.addPotionEffect(new PotionEffect(type, ticks, amplifier));
    }

    private List<LivingEntity> within(Player p, int radius) {
        return p.getNearbyEntities(radius, radius, radius).stream()
                .filter(t -> isTarget(t, p)).map(t -> (LivingEntity) t).toList();
    }

    // Temporary hollow glass box around a target, for 4 seconds
    private void prison(Location centre) {
        List<Block> placed = new ArrayList<>();
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 2; y++) {
                for (int z = -1; z <= 1; z++) {
                    if (x == 0 && z == 0 && (y == 0 || y == 1)) continue;
                    Block b = centre.clone().add(x, y, z).getBlock();
                    if (b.getType().isAir()) {
                        b.setType(Material.TINTED_GLASS);
                        placed.add(b);
                        walls.add(b);
                    }
                }
            }
        }
        getServer().getScheduler().runTaskLater(this, () -> placed.forEach(b -> {
            if (walls.remove(b)) b.setType(Material.AIR);
        }), 80L);
    }

    // Drags targets to the spot you are looking at for 4 seconds
    private void blackHole(Player p) {
        Block target = p.getTargetBlockExact(25);
        Location centre = target != null ? target.getLocation().add(0.5, 2, 0.5)
                : p.getEyeLocation().add(p.getLocation().getDirection().multiply(10));
        for (int i = 0; i < 16; i++) {
            getServer().getScheduler().runTaskLater(this, () -> {
                centre.getWorld().spawnParticle(Particle.DUST, centre, 80, 0.8, 0.8, 0.8, 0,
                        new Particle.DustOptions(Vfx.colour(Card.GRAVITY), 1.8f));
                for (Entity t : centre.getWorld().getNearbyEntities(centre, 8, 8, 8)) {
                    if (t == p || !isTarget(t, p)) continue;
                    Vector in = centre.toVector().subtract(t.getLocation().toVector());
                    if (in.lengthSquared() > 1) t.setVelocity(in.normalize().multiply(0.6));
                }
            }, i * 5L);
        }
    }

    LivingEntity aimed(Player p) {
        if (p.getTargetEntity(20) instanceof LivingEntity t && isTarget(t, p)) return t;
        msg(p, "Look at a player or mob within 20 blocks.");
        return null;
    }

    private void platform(Player p) {
        List<Block> placed = new ArrayList<>();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                Block b = p.getLocation().add(x, -1, z).getBlock();
                if (b.getType().isAir()) {
                    b.setType(Material.TINTED_GLASS);
                    placed.add(b);
                    walls.add(b);
                }
            }
        }
        getServer().getScheduler().runTaskLater(this, () -> placed.forEach(b -> {
            if (walls.remove(b)) b.setType(Material.AIR);
        }), 100L);
    }

    // Own cards plus any card currently borrowed with THIEF
    private List<Card> usable(Player p) {
        List<Card> cards = new ArrayList<>(hand(p));
        Card extra = borrowed.get(p.getUniqueId());
        if (extra != null && !cards.contains(extra)) cards.add(extra);
        return cards;
    }

    private boolean borrow(Player p) {
        List<Player> targets = new ArrayList<>(nearby(p).stream()
                .filter(t -> t instanceof Player).map(t -> (Player) t).toList());
        targets.sort(Comparator.comparingDouble(t -> t.getLocation().distanceSquared(p.getLocation())));
        for (Player target : targets) {
            List<Card> options = new ArrayList<>(hand(target));
            options.removeAll(hand(p));
            options.remove(Card.THIEF);
            options.remove(Card.JACK);
            if (options.isEmpty()) continue;
            Card card = options.get(random.nextInt(options.size()));
            UUID id = p.getUniqueId();
            int seconds = 30 + 10 * (level(p, Card.THIEF) - 1);
            borrowed.put(id, card);
            // The owner cannot use it while it is borrowed
            cooldowns.merge(target.getUniqueId() + ":" + card, System.currentTimeMillis() + seconds * 1000L, Math::max);
            msg(p, "You borrowed " + card + " for " + seconds + " seconds.");
            msg(target, p.getName() + " borrowed your " + card + " card.");
            getServer().getScheduler().runTaskLater(this, () -> borrowed.remove(id, card), seconds * 20L);
            return true;
        }
        msg(p, "No one within 6 blocks has a card you can borrow.");
        return false;
    }

    // Moves only the user back to where they were about 5 seconds ago
    private boolean rewind(Player p) {
        Deque<Location> trail = history.get(p.getUniqueId());
        if (trail == null || trail.isEmpty() || !trail.peekFirst().getWorld().equals(p.getWorld())) {
            msg(p, "Nowhere to rewind to yet.");
            return false;
        }
        p.leaveVehicle();
        p.setFallDistance(0);
        List<Location> past = new ArrayList<>(trail);
        int seconds = 5 + 2 * (level(p, Card.TIME) - 1);
        p.teleport(past.get(Math.max(0, past.size() - 1 - seconds)));
        trail.clear();
        return true;
    }

    // Lightning without fire: 3 hearts of damage before armour
    private boolean storm(Player p) {
        Block target = p.getTargetBlockExact(30);
        if (target == null) {
            msg(p, "Nothing in range to strike.");
            return false;
        }
        Location at = target.getLocation().add(0.5, 1, 0.5);
        p.getWorld().strikeLightningEffect(at);
        for (Entity t : p.getWorld().getNearbyEntities(at, 3, 3, 3)) {
            if (t instanceof LivingEntity living && !t.equals(p) && isTarget(t, p)) {
                strike(living, 6 + 2 * (level(p, Card.STORM) - 1), p);
            }
        }
        return true;
    }

    // MIRROR sends the next attack back to the attacker
    @EventHandler(ignoreCancelled = true)
    public void onMirrorHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (mirrors.getOrDefault(p.getUniqueId(), 0L) < System.currentTimeMillis()) return;
        Entity source = e.getDamager();
        if (source instanceof Projectile shot && shot.getShooter() instanceof Entity shooter) source = shooter;
        if (!(source instanceof LivingEntity attacker) || attacker.equals(p)) return;
        mirrors.remove(p.getUniqueId());
        double damage = e.getDamage();
        e.setCancelled(true);
        getServer().getScheduler().runTask(this, () -> attacker.damage(damage, p));
        p.playSound(p, Sound.ITEM_SHIELD_BLOCK, 1f, 1.4f);
    }

    // A death or disconnect wipes the rewind trail
    @EventHandler
    public void onQuit(PlayerQuitEvent e) { history.remove(e.getPlayer().getUniqueId()); }

    // Pulls every movable entity within 10 blocks towards the player
    private void pull(Player p, int radius) {
        for (Entity t : p.getNearbyEntities(radius, radius, radius)) {
            if (t instanceof ArmorStand || t instanceof Hanging || t instanceof Display
                            || t instanceof AbstractVillager) continue;
            if (t instanceof Player other && other.getGameMode() != GameMode.SURVIVAL) continue;
            if (teams.same(p, t)) continue;
            Vector in = p.getLocation().toVector().subtract(t.getLocation().toVector());
            double distance = in.length();
            if (distance < 1.5) continue;
            t.setVelocity(in.normalize().multiply(Math.min(1.8, distance * 0.22)).add(new Vector(0, 0.3, 0)));
        }
    }

    // Temporarily turns solid blocks within 5 blocks into nether blocks
    private void netherfy(Player p) {
        List<Block> changed = new ArrayList<>();
        Block centre = p.getLocation().getBlock();
        for (int x = -5; x <= 5; x++) {
            for (int y = -3; y <= 3; y++) {
                for (int z = -5; z <= 5; z++) {
                    if (x * x + y * y + z * z > 30) continue;
                    Block b = centre.getRelative(x, y, z);
                    // Leaves chests, spawners, bedrock and other temporary blocks alone
                    if (!b.getType().isOccluding() || b.getType().getHardness() < 0
                            || b.getState() instanceof TileState
                            || walls.contains(b) || nether.containsKey(b)) continue;
                    nether.put(b, b.getBlockData());
                    int roll = random.nextInt(10);
                    b.setType(roll == 0 ? Material.MAGMA_BLOCK
                            : roll < 3 ? Material.SOUL_SOIL : Material.NETHERRACK, false);
                    changed.add(b);
                }
            }
        }
        getServer().getScheduler().runTaskLater(this, () -> changed.forEach(b -> {
            BlockData old = nether.remove(b);
            if (old != null) b.setBlockData(old, false);
        }), 400L);
    }

    // ---------- reroller ----------

    private ItemStack reroller() {
        ItemStack item = new ItemStack(Material.POPPED_CHORUS_FRUIT);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Soul Reroller", NamedTextColor.GOLD));
        meta.lore(List.of(Component.text("Right-click to reroll your cards")));
        meta.getPersistentDataContainer().set(rerollKey, PersistentDataType.BYTE, (byte) 1);
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isReroller(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(rerollKey);
    }

    // Keeps the same number of cards. A blank player gets one back.
    private void reroll(Player p, ItemStack item) {
        List<Card> h = hand(p);
        int count = Math.max(1, h.size());
        if (count >= dealable().size()) {
            msg(p, "You already hold every card.");
            return;
        }
        List<Card> old = new ArrayList<>(h);
        List<Card> all = dealable();
        do {
            Collections.shuffle(all);
        } while (new HashSet<>(all.subList(0, count)).equals(new HashSet<>(old)));
        boolean jack = h.contains(Card.JACK);
        h.clear();
        h.addAll(all.subList(0, count));
        if (jack) h.set(0, Card.JACK); // rerolling never loses JACK
        item.setAmount(item.getAmount() - 1);
        save();
        p.playSound(p, Sound.ITEM_TOTEM_USE, 0.6f, 1.4f);
        List<Integer> every = new ArrayList<>();
        for (int i = 0; i < h.size(); i++) every.add(i);
        spin(p, new ArrayList<>(h), every, "Your new cards: " + h);
    }

    // ---------- restorer and upgrader ----------

    private ItemStack special(Material type, String name, String lore, NamespacedKey key) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.GOLD));
        meta.lore(List.of(Component.text(lore)));
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack restorer() {
        return special(Material.HEART_OF_THE_SEA, "Soul Restorer",
                "Right-click to win back a card slot", new NamespacedKey(this, "restorer"));
    }

    ItemStack upgrader() {
        return special(Material.DISC_FRAGMENT_5, "Card Upgrader",
                "Use at an altar to upgrade your equipped card", new NamespacedKey(this, "upgrader"));
    }

    // ---------- dragon egg ----------

    // In the off hand: 20 hearts in total, Resistance I and Regeneration I
    private void dragonEgg(Player p) {
        if (p.isDead()) {
            hideEggBar(p);
            return;
        }
        AttributeInstance health = p.getAttribute(Attribute.MAX_HEALTH);
        NamespacedKey key = new NamespacedKey(this, "dragon_egg");
        boolean active = health.getModifier(key) != null;
        if (p.getInventory().getItemInOffHand().getType() == Material.DRAGON_EGG) showEggBar(p);
        else hideEggBar(p);
        if (p.getInventory().getItemInOffHand().getType() == Material.DRAGON_EGG) {
            // Temporary, so it is never saved to the player
            if (!active) health.addTransientModifier(
                    new AttributeModifier(key, 20, AttributeModifier.Operation.ADD_NUMBER));
            p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 30, 0, true, false, true));
            // Regeneration only heals if it is left to count down, so renew it just before it ends
            PotionEffect regen = p.getPotionEffect(PotionEffectType.REGENERATION);
            if (regen == null || regen.getDuration() < 10) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 0, true, false, true));
            }
        } else if (active) {
            health.removeModifier(key);
            PotionEffect regen = p.getPotionEffect(PotionEffectType.REGENERATION);
            if (regen != null && regen.isAmbient() && !regen.hasParticles()) {
                p.removePotionEffect(PotionEffectType.REGENERATION);
            }
            if (p.getHealth() > health.getValue()) p.setHealth(health.getValue());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEggPlace(org.bukkit.event.block.BlockPlaceEvent e) {
        if (e.getHand() == org.bukkit.inventory.EquipmentSlot.OFF_HAND
                && e.getBlockPlaced().getType() == Material.DRAGON_EGG) {
            e.setCancelled(true);
        }
    }

    // ---------- egg tracker: everyone sees where the holder is ----------

    private final Map<UUID, net.kyori.adventure.bossbar.BossBar> eggBars = new HashMap<>();

    private void showEggBar(Player p) {
        Location at = p.getLocation();
        Component text = Component.text("Dragon Egg: " + p.getName() + " at " + at.getBlockX() + " "
                + at.getBlockY() + " " + at.getBlockZ() + " (" + at.getWorld().getName() + ")",
                NamedTextColor.LIGHT_PURPLE);
        var bar = eggBars.computeIfAbsent(p.getUniqueId(), id -> net.kyori.adventure.bossbar.BossBar.bossBar(
                text, 1f, net.kyori.adventure.bossbar.BossBar.Color.PURPLE,
                net.kyori.adventure.bossbar.BossBar.Overlay.PROGRESS));
        bar.name(text);
        getServer().getOnlinePlayers().forEach(o -> o.showBossBar(bar));
    }

    private void hideEggBar(Player p) {
        var bar = eggBars.remove(p.getUniqueId());
        if (bar != null) getServer().getOnlinePlayers().forEach(o -> o.hideBossBar(bar));
    }

    @EventHandler
    public void onEggHolderQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        hideEggBar(e.getPlayer());
    }

    // ---------- ultimate charge ----------

    private final Map<UUID, Integer> ultCharge = new HashMap<>();
    private final Map<UUID, Long> lastCharge = new HashMap<>();

    private int chargeNeeded() {
        return getConfig().getInt("ult-charge", 100); // 0 turns charging off
    }

    private int charge(Player p) {
        return ultCharge.getOrDefault(p.getUniqueId(), 0);
    }

    private void addCharge(Player p, int amount) {
        int before = charge(p);
        int after = Math.min(chargeNeeded(), before + amount);
        ultCharge.put(p.getUniqueId(), after);
        if (before < chargeNeeded() && after >= chargeNeeded()) {
            flash(p, Component.text("Ultimate charged!", NamedTextColor.GOLD));
            p.playSound(p, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.5f);
        }
    }

    // HIGH, so card moves can still be told apart and are not counted
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onChargeHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || isCardHit(victim)) return;
        Entity source = e.getDamager();
        if (source instanceof org.bukkit.entity.Projectile shot && shot.getShooter() instanceof Player shooter) {
            source = shooter;
        }
        if (!(source instanceof Player p) || p.equals(victim) || e.getFinalDamage() <= 0) return;
        long now = System.currentTimeMillis();
        if (now - lastCharge.getOrDefault(p.getUniqueId(), 0L) < 500) return; // no spam clicking
        lastCharge.put(p.getUniqueId(), now);
        addCharge(p, 5);
    }

    @EventHandler
    public void onChargeKill(org.bukkit.event.entity.EntityDeathEvent e) {
        if (e.getEntity() instanceof Player dead) {
            ultCharge.remove(dead.getUniqueId());
        } else if (e.getEntity() instanceof org.bukkit.entity.Enemy && e.getEntity().getKiller() != null) {
            addCharge(e.getEntity().getKiller(), 10);
        }
    }

    // ---------- items banned from ender chests ----------

    private boolean banned(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        Material type = item.getType();
        if (type == Material.DRAGON_EGG || type == Material.MACE
                || (type.name().startsWith("NETHERITE_") && !type.name().endsWith("_TEMPLATE"))) {
            return true;
        }
        // No sneaking them in inside a shulker box or bundle
        var meta = item.getItemMeta();
        if (meta instanceof org.bukkit.inventory.meta.BundleMeta bundle) {
            return bundle.getItems().stream().anyMatch(this::banned);
        }
        if (meta instanceof org.bukkit.inventory.meta.BlockStateMeta block
                && block.getBlockState() instanceof org.bukkit.block.ShulkerBox box) {
            return Arrays.stream(box.getInventory().getContents()).anyMatch(this::banned);
        }
        return false;
    }

    @EventHandler(ignoreCancelled = true)
    public void onEnderChestClick(InventoryClickEvent e) {
        var top = e.getView().getTopInventory();
        if (top.getType() != org.bukkit.event.inventory.InventoryType.ENDER_CHEST) return;
        boolean blocked = false;
        if (e.getRawSlot() >= 0 && e.getRawSlot() < top.getSize()) {
            var click = e.getClick();
            blocked = banned(e.getCursor())
                    || (click == org.bukkit.event.inventory.ClickType.NUMBER_KEY
                        && banned(e.getWhoClicked().getInventory().getItem(e.getHotbarButton())))
                    || (click == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND
                        && banned(e.getWhoClicked().getInventory().getItemInOffHand()));
        } else if (e.isShiftClick()) {
            blocked = banned(e.getCurrentItem());
        }
        if (blocked) {
            e.setCancelled(true);
            e.getWhoClicked().sendMessage(Component.text("That can't go in an ender chest.", NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEnderChestDrag(InventoryDragEvent e) {
        var top = e.getView().getTopInventory();
        if (top.getType() == org.bukkit.event.inventory.InventoryType.ENDER_CHEST
                && banned(e.getOldCursor())
                && e.getRawSlots().stream().anyMatch(slot -> slot < top.getSize())) {
            e.setCancelled(true);
        }
    }

    // ---------- card slot expander ----------

    private static final int BASE_SLOTS = 3;
    private static final int MAX_SLOTS = 5;

    private int maxCards(Player p) {
        return Math.min(MAX_SLOTS, BASE_SLOTS + levels.getInt(p.getUniqueId() + ".slots"));
    }

    ItemStack expander() {
        return special(Material.ARMADILLO_SCUTE, "Card Slot Expander",
                "Use at an expanding altar for an extra card slot", new NamespacedKey(this, "expander"));
    }

    private void expandSlots(Player p, ItemStack item) {
        if (maxCards(p) >= MAX_SLOTS) {
            msg(p, "You already have the maximum of " + MAX_SLOTS + " card slots.");
            return;
        }
        if (!altars.startExpansion(p, maxCards(p) - BASE_SLOTS + 1)) return;
        rules.endProtectionIfNearPlayers(p);
        item.setAmount(item.getAmount() - 1);
    }

    // Adds the slot and fills it; returns the new card
    Card addSlot(Player p) {
        levels.set(p.getUniqueId() + ".slots", maxCards(p) - BASE_SLOTS + 1);
        List<Card> h = hand(p);
        List<Card> options = dealable();
        options.removeAll(h);
        Card gained = brokenFirst(p, options);
        h.add(gained);
        save();
        return gained;
    }

    private boolean has(ItemStack item, NamespacedKey key) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    private void restore(Player p, ItemStack item) {
        List<Card> h = hand(p);
        if (h.size() >= maxCards(p)) {
            msg(p, "All your card slots are already filled.");
            return;
        }
        List<Card> options = dealable();
        options.removeAll(h);
        Card gained = brokenFirst(p, options);
        h.add(gained);
        item.setAmount(item.getAmount() - 1);
        save();
        p.playSound(p, Sound.ITEM_TOTEM_USE, 0.6f, 1.2f);
        msg(p, "You won back a card slot: " + gained);
    }

    private void upgradeCard(Player p, ItemStack item) {
        List<Card> h = hand(p);
        if (h.isEmpty()) {
            msg(p, "You have no card to upgrade.");
            return;
        }
        List<Card> shown = usable(p);
        Card card = shown.get(selected.getOrDefault(p.getUniqueId(), 0) % shown.size());
        if (isCracked(p, card)) {
            msg(p, "Repair that card before upgrading it.");
            return;
        }
        if (!h.contains(card) || level(p, card) >= MAX_LEVEL) {
            msg(p, "Equip one of your own cards that is below level 4.");
            return;
        }
        if (!altars.start(p, card, level(p, card) + 1)) return;
        rules.endProtectionIfNearPlayers(p);
        item.setAmount(item.getAmount() - 1);
    }

    // ---------- cracked cards ----------

    // Cracks the equipped card, or a random one if a borrowed card is equipped
    private void crack(Player p) {
        List<Card> h = hand(p);
        List<Card> shown = usable(p);
        Card equipped = shown.get(selected.getOrDefault(p.getUniqueId(), 0) % shown.size());
        Card card = h.contains(equipped) ? equipped : h.get(random.nextInt(h.size()));
        levels.set(p.getUniqueId() + ".CRACKED_" + card, true);
        msg(p, "Your " + card + " card cracked. Repair it before your next death or it breaks.");
    }

    private Card brokenFirst(Player p, List<Card> options) {
        return options.stream().filter(c -> isCracked(p, c)).findFirst()
                .orElseGet(() -> options.get(random.nextInt(options.size())));
    }

    private ItemStack repairer() {
        return special(Material.RESIN_BRICK, "Card Repairer",
                "Right-click to repair a cracked card", new NamespacedKey(this, "repairer"));
    }

    private void repairCard(Player p, ItemStack item) {
        List<Card> broken = new ArrayList<>(hand(p));
        broken.removeIf(c -> !isCracked(p, c));
        if (broken.isEmpty()) {
            msg(p, "You hold no cracked card. Restore a broken card first.");
            return;
        }
        List<Card> shown = usable(p);
        Card equipped = shown.get(selected.getOrDefault(p.getUniqueId(), 0) % shown.size());
        Card card = broken.contains(equipped) ? equipped : broken.get(0);
        levels.set(p.getUniqueId() + ".CRACKED_" + card, null);
        item.setAmount(item.getAmount() - 1);
        save();
        p.playSound(p, Sound.BLOCK_ANVIL_USE, 1f, 1.2f);
        msg(p, card + " repaired. It is level " + level(p, card) + " again.");
    }

    private ItemStack singleReroller() {
        return special(Material.PRISMARINE_CRYSTALS, "Card Swapper",
                "Right-click and choose one card to reroll", new NamespacedKey(this, "single_reroller"));
    }

    private void rerollOne(Player p, Card old) {
        ItemStack item = p.getInventory().getItemInMainHand();
        List<Card> h = hand(p);
        if (!has(item, swapKey) || !h.contains(old) || old == Card.JACK) {
            msg(p, "Hold the Card Swapper and pick one of your own cards.");
            return;
        }
        List<Card> options = dealable();
        options.removeAll(h);
        if (options.isEmpty()) {
            msg(p, "You already hold every card.");
            return;
        }
        Card gained = options.get(random.nextInt(options.size()));
        h.set(h.indexOf(old), gained);
        item.setAmount(item.getAmount() - 1);
        save();
        p.playSound(p, Sound.ITEM_TOTEM_USE, 0.6f, 1.6f);
        spin(p, new ArrayList<>(h), List.of(h.indexOf(gained)), "Swapped " + old + " for " + gained + ".");
    }

    // Stops the deck and reroller being used up in normal recipes
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack item : e.getInventory().getMatrix()) {
            if (isDeck(item) || isReroller(item) || has(item, restoreKey) || has(item, upgradeKey) || has(item, swapKey) || has(item, repairKey) || has(item, expandKey) || bounty.isContract(item)) {
                e.getInventory().setResult(null);
            }
        }
    }

    // Mobs and survival players, never villagers or armour stands
    // A valid target for this player's moves: teammates are left alone
    boolean isTarget(Entity t, Player source) {
        return isTarget(t) && !teams.same(source, t);
    }

    boolean isTarget(Entity t) {
        if (!(t instanceof LivingEntity) || t instanceof ArmorStand || t instanceof AbstractVillager) return false;
        return !(t instanceof Player other)
                || (other.getGameMode() == GameMode.SURVIVAL && !rules.isProtected(other));
    }

    private List<LivingEntity> nearby(Player p) {
        return p.getNearbyEntities(6, 6, 6).stream()
                .filter(t -> isTarget(t, p) && t.getLocation().distanceSquared(p.getLocation()) <= 36)
                .map(t -> (LivingEntity) t)
                .toList();
    }

    // Wall blocks must never drop items
    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (walls.contains(e.getBlock()) || nether.containsKey(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBoom(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> walls.contains(b) || nether.containsKey(b));
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityBoom(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> walls.contains(b) || nether.containsKey(b));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> walls.contains(b) || nether.containsKey(b))) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> walls.contains(b) || nether.containsKey(b))) e.setCancelled(true);
    }

    // ---------- stealing ----------

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(this::isDeck);
        Player victim = e.getPlayer();
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta skull = (SkullMeta) head.getItemMeta();
        skull.setOwningPlayer(victim);
        head.setItemMeta(skull);
        e.getDrops().add(head);
        history.remove(victim.getUniqueId());
        mirrors.remove(victim.getUniqueId());
        borrowed.remove(victim.getUniqueId());
        Player killer = victim.getKiller() != null ? victim.getKiller() : rules.lastAttacker(victim);

        // Reward first, so the killer's card is chosen before anything changes
        if (killer != null && !killer.equals(victim)) reward(killer, victim);

        // Every death costs one card slot, along with that card's upgrades
        List<Card> h = hand(victim);
        if (h.remove(Card.JACK)) {
            if (killer != null && !killer.equals(victim)) {
                hand(killer).add(Card.JACK); // even if their slots are full
                getServer().broadcast(Component.text(killer.getName() + " took the JACK card from "
                        + victim.getName() + "!", NamedTextColor.GOLD));
            } else {
                getServer().broadcast(Component.text("The JACK card was lost and can be given out again.",
                        NamedTextColor.GOLD));
            }
        }
        // One death cracks a card, the next breaks it. A last card is always safe.
        if (h.size() > 1) {
            Card broken = h.stream().filter(c -> isCracked(victim, c)).findFirst().orElse(null);
            if (broken != null) {
                h.remove(broken);
                msg(victim, "Your cracked " + broken + " card broke. Restore it, then repair it.");
            } else {
                crack(victim);
            }
        }
        save();
    }

    // A kill refills a lost slot, or upgrades the equipped card
    private void reward(Player killer, Player victim) {
        String pair = killer.getUniqueId() + ":" + victim.getUniqueId();
        long now = System.currentTimeMillis();
        if (steals.getOrDefault(pair, 0L) > now) return;
        steals.put(pair, now + getConfig().getLong("steal-cooldown-minutes") * 60000);

        List<Card> mine = hand(killer);
        if (mine.size() < maxCards(killer)) {
            List<Card> options = dealable();
            options.removeAll(mine);
            Card gained = brokenFirst(killer, options);
            mine.add(gained);
            msg(killer, "You won back a card slot: " + gained);
        } else {
            killer.getInventory().addItem(upgrader()).values()
                    .forEach(rest -> killer.getWorld().dropItem(killer.getLocation(), rest));
            msg(killer, "You earned a Card Upgrader. Use it at an altar.");
        }
        killer.playSound(killer, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        save();
    }

    void setLevel(Player p, Card card, int level) {
        levels.set(p.getUniqueId() + "." + card, level);
        save();
    }

    private boolean isCracked(Player p, Card card) {
        return levels.getBoolean(p.getUniqueId() + ".CRACKED_" + card);
    }

    private int level(Player p, Card card) {
        Integer borrowedLevel = levelOverride.get(p.getUniqueId());
        if (borrowedLevel != null && card != Card.JACK) return borrowedLevel;
        if (isCracked(p, card)) return 1;
        return levels.getInt(p.getUniqueId() + "." + card, 1);
    }

    // Level 1 = full cooldown, level 2 = 80%, level 3 = 60%, level 4 = 55%
    private long cooldownMillis(Player p, Card card, String path) {
        int level = level(p, card);
        return getConfig().getLong(path) * (level >= MAX_LEVEL ? 550 : 1200 - 200L * level);
    }

    // ---------- JACK of all trades: only one in the world ----------

    private final Map<UUID, Integer> levelOverride = new HashMap<>();
    private final Map<UUID, Card> jackRolled = new HashMap<>();
    private final Map<UUID, Long> jackRolledAt = new HashMap<>();
    private final Map<UUID, List<Card>> jackOffer = new HashMap<>();

    private static class JackMenu implements InventoryHolder {
        Inventory inventory;
        @Override
        public Inventory getInventory() { return inventory; }
    }

    // Every card that can be dealt at random
    private static List<Card> dealable() {
        List<Card> cards = new ArrayList<>(List.of(Card.values()));
        cards.remove(Card.JACK);
        return cards;
    }

    // What JACK can borrow: no cursed cards
    private List<Card> borrowable() {
        List<Card> cards = dealable();
        cards.removeAll(List.of(Card.THIEF, Card.GLASS, Card.BERSERK, Card.VOID));
        Collections.shuffle(cards);
        return cards;
    }

    private Card jackPassive(Player p) {
        UUID id = p.getUniqueId();
        if (System.currentTimeMillis() - jackRolledAt.getOrDefault(id, 0L) > 60000) {
            jackRolledAt.put(id, System.currentTimeMillis());
            jackRolled.put(id, borrowable().get(0));
            msg(p, "Jack passive: " + passiveText(jackRolled.get(id)));
        }
        return jackRolled.get(id);
    }

    // Runs another card's move one level below your JACK
    private boolean jackMove(Player p, boolean second) {
        List<Card> pool = borrowable();
        if (second) pool.remove(Card.ECHO); // needs two presses
        Card rolled = pool.get(0);
        levelOverride.put(p.getUniqueId(), Math.max(1, level(p, Card.JACK) - 1));
        try {
            msg(p, "Jack rolled " + rolled);
            return second ? secondary(p, rolled) : cast(p, rolled);
        } finally {
            levelOverride.remove(p.getUniqueId());
        }
    }

    // Three random ultimates; the offer stays the same until one is used
    private void openJackMenu(Player p) {
        List<Card> offer = jackOffer.computeIfAbsent(p.getUniqueId(), id -> borrowable().subList(0, 3));
        JackMenu menu = new JackMenu();
        menu.inventory = getServer().createInventory(menu, 9, Component.text("Wild Card: pick an ultimate"));
        for (int i = 0; i < offer.size(); i++) {
            menu.inventory.setItem(2 + 2 * i, face(offer.get(i), false));
        }
        p.openInventory(menu.inventory);
    }

    @EventHandler
    public void onJackPick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof JackMenu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        List<Card> offer = jackOffer.get(p.getUniqueId());
        int slot = e.getRawSlot();
        if (offer == null || !hand(p).contains(Card.JACK) || (slot != 2 && slot != 4 && slot != 6)) return;
        Card chosen = offer.get((slot - 2) / 2);
        getServer().getScheduler().runTask(this, () -> {
            p.closeInventory();
            String key = p.getUniqueId() + ":" + Card.JACK + ":3";
            if (cooldowns.getOrDefault(key, 0L) > System.currentTimeMillis()
                    || charge(p) < chargeNeeded() || isSilenced(p) || !special(p, chosen)) return;
            jackOffer.remove(p.getUniqueId());
            ultCharge.remove(p.getUniqueId());
            startDelay(p);
            cooldowns.put(key, System.currentTimeMillis() + getConfig().getLong("special-cooldown") * 1000);
            flash(p, Component.text("WILD CARD: " + chosen, textColour(Card.JACK)));
        });
    }

    @EventHandler
    public void onJackDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof JackMenu) e.setCancelled(true);
    }

    private String jackOwner() {
        for (var entry : hands.entrySet()) {
            if (entry.getValue().contains(Card.JACK)) {
                return getServer().getOfflinePlayer(entry.getKey()).getName();
            }
        }
        return null;
    }

    // ---------- commands ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 2 && args[0].equalsIgnoreCase("altar")) {
            if (!(sender instanceof Player admin) || !sender.hasPermission("soulcards.admin")) return false;
            altars.command(admin, args[1]);
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("jack")) {
            if (!sender.hasPermission("soulcards.admin")) return false;
            Player target = getServer().getPlayerExact(args[1]);
            if (target == null) return false;
            String owner = jackOwner();
            if (owner != null) {
                sender.sendMessage(owner + " already has the only Jack card.");
                return true;
            }
            hand(target).add(Card.JACK);
            save();
            getServer().broadcast(Component.text(target.getName() + " received the only JACK card!",
                    NamedTextColor.GOLD));
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("resetlimit")) {
            if (!sender.hasPermission("soulcards.admin")) return false;
            sender.sendMessage(rules.resetLimit(args[1]) ? "Limit reset." : "That item has no limit.");
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reset")) {
            if (!sender.hasPermission("soulcards.admin")) return false;
            Player target = getServer().getPlayerExact(args[1]);
            if (target == null) return false;
            hands.remove(target.getUniqueId());
            levels.set(target.getUniqueId().toString(), null);
            setup(target);
            msg(target, "Your cards were reset: " + hand(target));
            return true;
        }
        if (!(sender instanceof Player p)) return false;
        if (args.length == 1 && args[0].equalsIgnoreCase("menu")) {
            openMenu(p, false);
            return true;
        }
        if (args.length == 0) {
            msg(p, "Your cards: " + (hand(p).isEmpty() ? "none (blank)" : hand(p).toString()));
            return true;
        }
        if (args.length != 3 || !args[0].equalsIgnoreCase("give")) return false;

        Player target = getServer().getPlayerExact(args[1]);
        if (target == null || target.equals(p) || !target.getWorld().equals(p.getWorld())
                || target.getLocation().distanceSquared(p.getLocation()) > 100) {
            msg(p, "That player must be within 10 blocks.");
            return true;
        }
        Card card;
        try {
            card = Card.valueOf(args[2].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            msg(p, "Unknown card.");
            return true;
        }
        if (hand(p).size() <= 1) {
            msg(p, "You can't give away your last card.");
            return true;
        }
        if (isCracked(p, card)) {
            msg(p, "Repair that card before giving it away.");
            return true;
        }
        if (!hand(p).contains(card) || hand(target).contains(card)) {
            msg(p, "You don't have that card, or they already do.");
            return true;
        }
        if (hand(target).size() >= maxCards(target)) {
            msg(p, "Their card slots are full.");
            return true;
        }
        hand(p).remove(card);
        hand(target).add(card);
        save();
        msg(p, "You gave " + card + " to " + target.getName() + ".");
        msg(target, p.getName() + " gave you " + card + ".");
        return true;
    }
}
