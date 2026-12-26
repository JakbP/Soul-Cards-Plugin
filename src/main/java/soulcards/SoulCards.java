package soulcards;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ShapelessRecipe;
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

public class SoulCards extends JavaPlugin implements Listener {

    enum Card { DASH, GRAPPLE, WALL, FROST, PULSE, VANISH, STRENGTH, INFERNO, GRAVITY, MIRROR, THIEF, TIME, STORM }

    private final Map<UUID, List<Card>> hands = new HashMap<>();
    private final Map<UUID, Integer> selected = new HashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<String, Long> steals = new HashMap<>();
    private final Set<Block> walls = new HashSet<>();
    private final Map<Block, BlockData> nether = new HashMap<>();
    private NamespacedKey rerollKey;
    private Rules rules;
    private final Map<UUID, Deque<Location>> history = new HashMap<>();
    private final Map<UUID, Long> mirrors = new HashMap<>();
    private final Map<UUID, Card> borrowed = new HashMap<>();
    private final Random random = new Random();
    private NamespacedKey deckKey;
    private File dataFile;
    private YamlConfiguration data;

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
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        for (String id : data.getKeys(false)) {
            List<Card> hand = new ArrayList<>();
            for (String name : data.getStringList(id)) hand.add(Card.valueOf(name));
            hands.put(UUID.fromString(id), hand);
        }
        getServer().getPluginManager().registerEvents(this, this);
        rules = new Rules(this);
        getServer().getPluginManager().registerEvents(rules, this);
        getServer().getOnlinePlayers().forEach(this::setup);
        // Remembers roughly the last 5 seconds of positions for TIME
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(p -> {
            if (p.isDead()) return;
            Deque<Location> trail = history.computeIfAbsent(p.getUniqueId(), id -> new ArrayDeque<>());
            trail.addLast(p.getLocation());
            while (trail.size() > 6) trail.removeFirst();
        }), 0L, 20L);
    }

    @Override
    public void onDisable() {
        walls.forEach(b -> b.setType(Material.AIR));
        walls.clear();
        nether.forEach((b, old) -> b.setBlockData(old, false));
        nether.clear();
    }

    // ---------- data and deck item ----------

    private List<Card> hand(Player p) {
        return hands.computeIfAbsent(p.getUniqueId(), id -> {
            List<Card> all = new ArrayList<>(List.of(Card.values()));
            Collections.shuffle(all);
            return new ArrayList<>(all.subList(0, 3));
        });
    }

    private void save() {
        hands.forEach((id, h) -> data.set(id.toString(), h.stream().map(Enum::name).toList()));
        try {
            data.save(dataFile);
        } catch (IOException e) {
            getLogger().severe("Could not save data.yml: " + e.getMessage());
        }
    }

    private boolean isDeck(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(deckKey);
    }

    private void setup(Player p) {
        hand(p);
        save();
        p.discoverRecipe(rerollKey);
        for (ItemStack item : p.getInventory().getContents()) {
            if (isDeck(item)) {
                ItemMeta old = item.getItemMeta();
                old.setItemModel(new NamespacedKey(this, "soul_deck"));
                item.setItemMeta(old);
                return;
            }
        }
        ItemStack deck = new ItemStack(Material.PAPER);
        ItemMeta meta = deck.getItemMeta();
        meta.displayName(Component.text("Soul Deck", NamedTextColor.LIGHT_PURPLE));
        meta.lore(List.of(Component.text("Right-click: use card"),
                Component.text("Sneak + right-click: card menu"),
                Component.text("Swap hands key: second ability")));
        meta.getPersistentDataContainer().set(deckKey, PersistentDataType.BYTE, (byte) 1);
        meta.setItemModel(new NamespacedKey(this, "soul_deck"));
        deck.setItemMeta(meta);
        if (!p.getInventory().addItem(deck).isEmpty()) {
            msg(p, "Your inventory is full. Make space and rejoin to get your deck.");
        }
    }

    private void msg(Player p, String text) {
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
        if (!isDeck(e.getItem())) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        List<Card> h = usable(p);
        if (h.isEmpty()) {
            msg(p, "You are blank. Kill bare-handed or get a card traded to you.");
            return;
        }
        int i = selected.getOrDefault(p.getUniqueId(), 0) % h.size();
        if (p.isSneaking()) {
            openMenu(p);
            return;
        }
        Card card = h.get(i);
        String key = p.getUniqueId() + ":" + card;
        long now = System.currentTimeMillis();
        long left = cooldowns.getOrDefault(key, 0L) - now;
        if (left > 0) {
            p.sendActionBar(Component.text(card + " ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
            return;
        }
        if (cast(p, card)) {
            cooldowns.put(key, now + getConfig().getLong("cooldowns." + card.name().toLowerCase()) * 1000);
            p.sendActionBar(Component.text("Used " + card, NamedTextColor.GREEN));
            effects(p, card);
        }
    }

    // ---------- menu ----------

    private static class Menu implements InventoryHolder {
        Inventory inventory;
        @Override
        public Inventory getInventory() { return inventory; }
    }

    private Material icon(Card card) {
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
        };
    }

    private void openMenu(Player p) {
        Menu menu = new Menu();
        menu.inventory = getServer().createInventory(menu, 18, Component.text("Your Soul Cards"));
        List<Card> h = usable(p);
        for (int i = 0; i < h.size(); i++) {
            Card card = h.get(i);
            long left = cooldowns.getOrDefault(p.getUniqueId() + ":" + card, 0L) - System.currentTimeMillis();
            ItemStack item = new ItemStack(icon(card));
            ItemMeta meta = item.getItemMeta();
            meta.displayName(Component.text(card.name(), NamedTextColor.AQUA));
            meta.lore(List.of(left > 0
                    ? Component.text("Ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED)
                    : Component.text("Ready", NamedTextColor.GREEN)));
            meta.setEnchantmentGlintOverride(i == selected.getOrDefault(p.getUniqueId(), 0) % h.size());
            item.setItemMeta(meta);
            menu.inventory.setItem(i, item);
        }
        p.openInventory(menu.inventory);
        p.playSound(p, Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= usable(p).size()) return;
        selected.put(p.getUniqueId(), slot);
        p.playSound(p, Sound.UI_BUTTON_CLICK, 1f, 1f);
        p.sendActionBar(Component.text("Selected: " + usable(p).get(slot), NamedTextColor.AQUA));
        getServer().getScheduler().runTask(this, () -> p.closeInventory());
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    // ---------- particles and sounds ----------

    private void effects(Player p, Card card) {
        World w = p.getWorld();
        Location at = p.getLocation().add(0, 1, 0);
        switch (card) {
            case DASH -> burst(w, at, Particle.CLOUD, 25, Sound.ENTITY_ENDER_DRAGON_FLAP);
            case GRAPPLE -> burst(w, at, Particle.CRIT, 30, Sound.ENTITY_FISHING_BOBBER_RETRIEVE);
            case WALL -> burst(w, at, Particle.END_ROD, 25, Sound.BLOCK_GLASS_PLACE);
            case FROST -> {
                ring(w, at, Particle.SNOWFLAKE);
                w.playSound(at, Sound.BLOCK_GLASS_BREAK, 1f, 0.6f);
            }
            case PULSE -> {
                ring(w, at, Particle.END_ROD);
                w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.4f);
            }
            case VANISH -> burst(w, at, Particle.LARGE_SMOKE, 40, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE);
            case STRENGTH -> burst(w, at, Particle.CRIT, 40, Sound.ENTITY_RAVAGER_ROAR);
            case INFERNO -> burst(w, at, Particle.FLAME, 60, Sound.ITEM_FIRECHARGE_USE);
            case GRAVITY -> burst(w, at, Particle.PORTAL, 120, Sound.ENTITY_ENDERMAN_TELEPORT);
            case MIRROR -> burst(w, at, Particle.END_ROD, 30, Sound.BLOCK_AMETHYST_BLOCK_CHIME);
            case THIEF -> burst(w, at, Particle.SOUL, 30, Sound.ENTITY_ITEM_PICKUP);
            case TIME -> burst(w, at, Particle.PORTAL, 60, Sound.BLOCK_BEACON_DEACTIVATE);
            case STORM -> { }
        }
    }

    private void burst(World w, Location at, Particle particle, int count, Sound sound) {
        w.spawnParticle(particle, at, count, 0.4, 0.6, 0.4, 0.05);
        w.playSound(at, sound, 1f, 1f);
    }

    // Circle matching the 6 block ability radius
    private void ring(World w, Location centre, Particle particle) {
        for (int degrees = 0; degrees < 360; degrees += 8) {
            double r = Math.toRadians(degrees);
            w.spawnParticle(particle, centre.clone().add(Math.cos(r) * 6, 0, Math.sin(r) * 6), 2, 0, 0, 0, 0);
        }
    }

    private boolean cast(Player p, Card card) {
        switch (card) {
            case DASH -> p.setVelocity(p.getLocation().getDirection().multiply(1.6).setY(0.3));
            case GRAPPLE -> {
                Block target = p.getTargetBlockExact(30);
                if (target == null) {
                    msg(p, "Nothing in range to grapple.");
                    return false;
                }
                Vector pull = target.getLocation().add(0.5, 1, 0.5).toVector()
                        .subtract(p.getLocation().toVector());
                p.setVelocity(pull.normalize().multiply(1.8).add(new Vector(0, 0.3, 0)));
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
                }), 100L);
            }
            case FROST -> nearby(p).forEach(t ->
                    t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 2)));
            case PULSE -> nearby(p).forEach(t -> {
                Vector away = t.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
                if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
                t.setVelocity(away.normalize().multiply(1.4).setY(0.5));
            });
            case VANISH -> p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 100, 0));
            case STRENGTH -> p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 300, 1));
            case INFERNO -> {
                p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 400, 0));
                netherfy(p);
            }
            case MIRROR -> mirrors.put(p.getUniqueId(), System.currentTimeMillis() + 5000);
            case THIEF -> { return borrow(p); }
            case TIME -> { return rewind(p); }
            case STORM -> { return storm(p); }
            case GRAVITY -> pull(p);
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
        String key = p.getUniqueId() + ":" + card + ":2";
        long now = System.currentTimeMillis();
        long left = cooldowns.getOrDefault(key, 0L) - now;
        if (left > 0) {
            p.sendActionBar(Component.text("Second ability ready in " + (left / 1000 + 1) + "s",
                    NamedTextColor.RED));
            return;
        }
        if (!secondary(p, card)) return;
        cooldowns.put(key, now + getConfig().getLong("secondary-cooldown") * 1000);
        burst(p.getWorld(), p.getLocation().add(0, 1, 0), Particle.ENCHANT, 40,
                Sound.ENTITY_EVOKER_CAST_SPELL);
        p.sendActionBar(Component.text("Used " + card + " second ability", NamedTextColor.GREEN));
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
            case INFERNO -> nearby(p).forEach(t -> t.setFireTicks(100));
            case GRAVITY -> {
                for (Entity t : p.getNearbyEntities(10, 10, 10)) {
                    if (t instanceof ArmorStand || t instanceof Hanging || t instanceof Display
                            || t instanceof AbstractVillager) continue;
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
            case STORM -> nearby(p).forEach(t -> {
                t.getWorld().strikeLightningEffect(t.getLocation());
                t.damage(4, p);
            });
        }
        return true;
    }

    private LivingEntity aimed(Player p) {
        if (p.getTargetEntity(20) instanceof LivingEntity t && isTarget(t)) return t;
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
            if (options.isEmpty()) continue;
            Card card = options.get(random.nextInt(options.size()));
            UUID id = p.getUniqueId();
            borrowed.put(id, card);
            // The owner cannot use it while it is borrowed
            cooldowns.merge(target.getUniqueId() + ":" + card, System.currentTimeMillis() + 30000, Math::max);
            msg(p, "You borrowed " + card + " for 30 seconds.");
            msg(target, p.getName() + " borrowed your " + card + " card.");
            getServer().getScheduler().runTaskLater(this, () -> borrowed.remove(id, card), 600L);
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
        p.teleport(trail.peekFirst());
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
            if (t instanceof LivingEntity living && !t.equals(p) && isTarget(t)) {
                living.damage(6, p);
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
    private void pull(Player p) {
        for (Entity t : p.getNearbyEntities(10, 10, 10)) {
            if (t instanceof ArmorStand || t instanceof Hanging || t instanceof Display
                            || t instanceof AbstractVillager) continue;
            if (t instanceof Player other && other.getGameMode() != GameMode.SURVIVAL) continue;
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
        if (count >= Card.values().length) {
            msg(p, "You already hold every card.");
            return;
        }
        List<Card> old = new ArrayList<>(h);
        List<Card> all = new ArrayList<>(List.of(Card.values()));
        do {
            Collections.shuffle(all);
        } while (new HashSet<>(all.subList(0, count)).equals(new HashSet<>(old)));
        h.clear();
        h.addAll(all.subList(0, count));
        item.setAmount(item.getAmount() - 1);
        save();
        p.playSound(p, Sound.ITEM_TOTEM_USE, 0.6f, 1.4f);
        msg(p, "Your new cards: " + h);
    }

    // Stops the deck and reroller being used up in normal recipes
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack item : e.getInventory().getMatrix()) {
            if (isDeck(item) || isReroller(item)) e.getInventory().setResult(null);
        }
    }

    // Mobs and survival players, never villagers or armour stands
    private boolean isTarget(Entity t) {
        if (!(t instanceof LivingEntity) || t instanceof ArmorStand || t instanceof AbstractVillager) return false;
        return !(t instanceof Player other) || other.getGameMode() == GameMode.SURVIVAL;
    }

    private List<LivingEntity> nearby(Player p) {
        return p.getNearbyEntities(6, 6, 6).stream()
                .filter(t -> isTarget(t) && t.getLocation().distanceSquared(p.getLocation()) <= 36)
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
        history.remove(victim.getUniqueId());
        mirrors.remove(victim.getUniqueId());
        borrowed.remove(victim.getUniqueId());
        Player killer = victim.getKiller() != null ? victim.getKiller() : rules.lastAttacker(victim);
        if (killer == null || killer.equals(victim)) return;

        List<Card> mine = hand(killer);
        // A blank player only earns a card with an empty main hand
        if (mine.isEmpty() && !killer.getInventory().getItemInMainHand().getType().isAir()) return;

        String pair = killer.getUniqueId() + ":" + victim.getUniqueId();
        long now = System.currentTimeMillis();
        if (steals.getOrDefault(pair, 0L) > now) return;

        List<Card> options = new ArrayList<>(hand(victim));
        options.removeAll(mine);
        if (options.isEmpty()) return;

        Card taken = options.get(random.nextInt(options.size()));
        hand(victim).remove(taken);
        mine.add(taken);
        steals.put(pair, now + getConfig().getLong("steal-cooldown-minutes") * 60000);
        save();
        killer.playSound(killer, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        victim.getWorld().spawnParticle(Particle.SOUL, victim.getLocation().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.05);
        msg(killer, "You stole " + taken + " from " + victim.getName() + ".");
        msg(victim, killer.getName() + " stole your " + taken + " card.");
    }

    // ---------- commands ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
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
            setup(target);
            msg(target, "Your cards were reset: " + hand(target));
            return true;
        }
        if (!(sender instanceof Player p)) return false;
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
        if (!hand(p).contains(card) || hand(target).contains(card)) {
            msg(p, "You don't have that card, or they already do.");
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
