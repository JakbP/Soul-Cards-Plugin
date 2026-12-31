package soulcards;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.*;

// Bounty Contract: pick a player and follow a red line towards them
class Bounty implements Listener {

    private static class Hunt {
        UUID target;
        int left;      // seconds, counting only while both are online
        boolean close; // already told they are nearby
    }

    private static class Menu implements InventoryHolder {
        Inventory inventory;
        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final SoulCards plugin;
    private final Teams teams;
    private final Rules rules;
    private final NamespacedKey key;
    private final File file;
    private final Map<UUID, Hunt> hunts = new HashMap<>(); // hunter -> hunt
    private int ticks;

    Bounty(SoulCards plugin, Teams teams, Rules rules) {
        this.plugin = plugin;
        this.teams = teams;
        this.rules = rules;
        key = new NamespacedKey(plugin, "bounty");
        ShapelessRecipe recipe = new ShapelessRecipe(key, item());
        recipe.addIngredient(Material.PLAYER_HEAD);
        recipe.addIngredient(Material.TRIAL_KEY);
        plugin.getServer().addRecipe(recipe);
        plugin.getServer().getOnlinePlayers().forEach(p -> p.discoverRecipe(key));

        file = new File(plugin.getDataFolder(), "bounties.yml");
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
        for (String hunter : saved.getKeys(false)) {
            Hunt hunt = new Hunt();
            hunt.target = UUID.fromString(saved.getString(hunter + ".target"));
            hunt.left = saved.getInt(hunter + ".left");
            hunts.put(UUID.fromString(hunter), hunt);
        }
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 10L);
    }

    private void save() {
        YamlConfiguration saved = new YamlConfiguration();
        hunts.forEach((hunter, hunt) -> {
            saved.set(hunter + ".target", hunt.target.toString());
            saved.set(hunter + ".left", hunt.left);
        });
        try {
            saved.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save bounties: " + ex.getMessage());
        }
    }

    private ItemStack item() {
        ItemStack item = new ItemStack(Material.PAPER);
        item.editMeta(meta -> {
            meta.displayName(Component.text("Bounty Contract", NamedTextColor.RED)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text("Right-click to choose who to hunt", NamedTextColor.GRAY)));
            meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "bounty"),
                    PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    boolean isContract(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    private static void say(Player p, String text) {
        p.sendMessage(Component.text(text, NamedTextColor.RED));
    }

    private boolean huntable(Player hunter, Player target) {
        return !target.equals(hunter) && target.getGameMode() == GameMode.SURVIVAL
                && !rules.isProtected(target) && !teams.same(hunter, target);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!isContract(e.getItem())) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (hunts.containsKey(p.getUniqueId())) {
            say(p, "You are already hunting someone.");
            return;
        }
        List<Player> targets = plugin.getServer().getOnlinePlayers().stream()
                .filter(t -> huntable(p, t)).map(t -> (Player) t).limit(54).toList();
        if (targets.isEmpty()) {
            say(p, "There is nobody you can hunt right now.");
            return;
        }
        Menu menu = new Menu();
        menu.inventory = plugin.getServer().createInventory(menu, (targets.size() + 8) / 9 * 9,
                Component.text("Choose your target"));
        for (Player target : targets) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(SkullMeta.class, meta -> {
                meta.setOwningPlayer(target);
                meta.displayName(Component.text(target.getName(), NamedTextColor.RED)
                        .decoration(TextDecoration.ITALIC, false));
            });
            menu.inventory.addItem(head);
        }
        p.openInventory(menu.inventory);
    }

    @EventHandler
    public void onPick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        if (e.getRawSlot() < 0 || e.getRawSlot() >= e.getView().getTopInventory().getSize()
                || !(e.getWhoClicked() instanceof Player p)) return;
        ItemStack head = e.getCurrentItem();
        if (head == null || !(head.getItemMeta() instanceof SkullMeta skull)
                || skull.getOwningPlayer() == null) return;
        Player target = plugin.getServer().getPlayer(skull.getOwningPlayer().getUniqueId());
        if (target == null || !huntable(p, target) || hunts.containsKey(p.getUniqueId())) return;
        ItemStack held = p.getInventory().getItemInMainHand();
        if (!isContract(held)) held = p.getInventory().getItemInOffHand();
        if (!isContract(held)) return;
        held.setAmount(held.getAmount() - 1);

        Hunt hunt = new Hunt();
        hunt.target = target.getUniqueId();
        hunt.left = plugin.getConfig().getInt("bounty-minutes", 10) * 60;
        hunts.put(p.getUniqueId(), hunt);
        save();
        plugin.getServer().getScheduler().runTask(plugin, () -> p.closeInventory());
        say(p, "You are now hunting " + target.getName() + ". Follow the red line.");
        say(target, "Someone has taken out a bounty on you.");
        target.playSound(target, Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 1f);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    private void tick() {
        boolean second = ++ticks % 2 == 0;
        boolean changed = false;
        for (var entry : new ArrayList<>(hunts.entrySet())) {
            Player p = plugin.getServer().getPlayer(entry.getKey());
            Hunt hunt = entry.getValue();
            Player target = plugin.getServer().getPlayer(hunt.target);
            if (p == null || target == null || p.isDead() || target.isDead()) continue;
            if (second && --hunt.left <= 0) {
                hunts.remove(entry.getKey());
                say(p, "Your bounty has run out.");
                changed = true;
                continue;
            }
            if (!p.getWorld().equals(target.getWorld())) {
                if (second) p.sendActionBar(Component.text("Your target is in another dimension.",
                        NamedTextColor.RED));
                continue;
            }
            Location from = p.getLocation();
            double distance = from.distance(target.getLocation());
            if (distance <= 10) {
                if (!hunt.close) say(p, "You feel your target's presence nearby...");
                hunt.close = true;
                continue; // no line up close: find them yourself
            }
            if (distance > 15) hunt.close = false; // stops the message repeating at the edge
            // Flat direction only, so height and distance stay secret
            var way = target.getLocation().toVector().subtract(from.toVector()).setY(0);
            if (way.lengthSquared() < 0.01) continue;
            way.normalize();
            Particle.DustOptions red = new Particle.DustOptions(Color.RED, 1f);
            for (double d = 1; d <= 6; d += 0.4) {
                // Only the hunter sees it
                p.spawnParticle(Particle.DUST, from.clone().add(way.getX() * d, 0.3, way.getZ() * d),
                        1, 0, 0, 0, 0, red);
            }
        }
        if (changed || ticks % 60 == 0) save();
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getPlayer();
        Player killer = victim.getKiller();
        if (killer != null) {
            Hunt hunt = hunts.get(killer.getUniqueId());
            if (hunt != null && hunt.target.equals(victim.getUniqueId())) {
                hunts.remove(killer.getUniqueId());
                plugin.getServer().broadcast(Component.text(killer.getName() + " claimed the bounty on "
                        + victim.getName() + "!", NamedTextColor.GOLD));
            }
        }
        if (hunts.remove(victim.getUniqueId()) != null) say(victim, "You died, so your bounty is lost.");
        save();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipe(key);
    }
}
