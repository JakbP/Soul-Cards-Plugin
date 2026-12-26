package soulcards;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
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

    enum Card { DASH, GRAPPLE, WALL, FROST, PULSE, VANISH }

    private final Map<UUID, List<Card>> hands = new HashMap<>();
    private final Map<UUID, Integer> selected = new HashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<String, Long> steals = new HashMap<>();
    private final Set<Block> walls = new HashSet<>();
    private final Random random = new Random();
    private NamespacedKey deckKey;
    private File dataFile;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        deckKey = new NamespacedKey(this, "deck");
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        for (String id : data.getKeys(false)) {
            List<Card> hand = new ArrayList<>();
            for (String name : data.getStringList(id)) hand.add(Card.valueOf(name));
            hands.put(UUID.fromString(id), hand);
        }
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getOnlinePlayers().forEach(this::setup);
    }

    @Override
    public void onDisable() {
        walls.forEach(b -> b.setType(Material.AIR));
        walls.clear();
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
        for (ItemStack item : p.getInventory().getContents()) {
            if (isDeck(item)) return;
        }
        ItemStack deck = new ItemStack(Material.PAPER);
        ItemMeta meta = deck.getItemMeta();
        meta.displayName(Component.text("Soul Deck", NamedTextColor.LIGHT_PURPLE));
        meta.lore(List.of(Component.text("Right-click: use card"),
                Component.text("Sneak + right-click: card menu")));
        meta.getPersistentDataContainer().set(deckKey, PersistentDataType.BYTE, (byte) 1);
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
        if (!isDeck(e.getItem())) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        List<Card> h = hand(p);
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
        };
    }

    private void openMenu(Player p) {
        Menu menu = new Menu();
        menu.inventory = getServer().createInventory(menu, 9, Component.text("Your Soul Cards"));
        List<Card> h = hand(p);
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
        if (slot < 0 || slot >= hand(p).size()) return;
        selected.put(p.getUniqueId(), slot);
        p.playSound(p, Sound.UI_BUTTON_CLICK, 1f, 1f);
        p.sendActionBar(Component.text("Selected: " + hand(p).get(slot), NamedTextColor.AQUA));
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
        }
        return true;
    }

    private List<Player> nearby(Player p) {
        return p.getWorld().getPlayers().stream()
                .filter(t -> !t.equals(p) && t.getGameMode() == GameMode.SURVIVAL
                        && t.getLocation().distanceSquared(p.getLocation()) <= 36)
                .toList();
    }

    // Wall blocks must never drop items
    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (walls.contains(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBoom(BlockExplodeEvent e) { e.blockList().removeAll(walls); }

    @EventHandler(ignoreCancelled = true)
    public void onEntityBoom(EntityExplodeEvent e) { e.blockList().removeAll(walls); }

    @EventHandler(ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(walls::contains)) e.setCancelled(true);
    }

    // ---------- stealing ----------

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(this::isDeck);
        Player victim = e.getPlayer();
        Player killer = victim.getKiller();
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
