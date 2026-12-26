package soulcards;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.*;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.File;
import java.io.IOException;
import java.util.*;

// Item limits, mace cooldown and combat logging
public class Rules implements Listener {

    private static final Map<Material, Integer> LIMITS = Map.of(
            Material.NETHERITE_HELMET, 1, Material.NETHERITE_CHESTPLATE, 1,
            Material.NETHERITE_LEGGINGS, 1, Material.NETHERITE_BOOTS, 1,
            Material.NETHERITE_SWORD, 1, Material.NETHERITE_AXE, 1,
            Material.MACE, 3);

    private final SoulCards plugin;
    private final File file;
    private final YamlConfiguration made;
    private final Map<UUID, Long> maceReady = new HashMap<>();
    private final Map<UUID, Long> combat = new HashMap<>();
    private final Map<UUID, UUID> attackers = new HashMap<>();

    Rules(SoulCards plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "limits.yml");
        made = YamlConfiguration.loadConfiguration(file);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    private void save() {
        try {
            made.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save limits.yml: " + e.getMessage());
        }
    }

    boolean resetLimit(String name) {
        Material type = Material.matchMaterial(name);
        if (type == null || !LIMITS.containsKey(type)) return false;
        made.set(type.name(), 0);
        save();
        return true;
    }

    // ---------- limits ----------

    private boolean full(Material type) {
        return LIMITS.containsKey(type) && made.getInt(type.name()) >= LIMITS.get(type);
    }

    private void take(InventoryClickEvent e) {
        if (e.getCurrentItem() == null) return;
        Material type = e.getCurrentItem().getType();
        if (!LIMITS.containsKey(type)) return;
        // Only a plain click with an empty cursor, so one click always means one item
        boolean plain = (e.getClick() == ClickType.LEFT || e.getClick() == ClickType.RIGHT)
                && e.getCursor().getType().isAir();
        if (full(type) || !plain) {
            e.setCancelled(true);
            e.getWhoClicked().sendMessage(Component.text(full(type)
                    ? "The server limit for this item has been reached."
                    : "Click it normally with an empty cursor.", NamedTextColor.RED));
            return;
        }
        made.set(type.name(), made.getInt(type.name()) + 1);
        save();
        plugin.getServer().broadcast(Component.text(e.getWhoClicked().getName() + " made a "
                + type.name() + " (" + made.getInt(type.name()) + "/" + LIMITS.get(type) + ")",
                NamedTextColor.GOLD));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent e) {
        take(e);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSmith(SmithItemEvent e) { take(e); }

    @EventHandler(ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent e) {
        if (LIMITS.containsKey(e.getResult().getType())) e.setCancelled(true);
    }

    // ---------- mace cooldown ----------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMace(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (p.getInventory().getItemInMainHand().getType() != Material.MACE) return;
        long now = System.currentTimeMillis();
        long left = maceReady.getOrDefault(p.getUniqueId(), 0L) - now;
        if (left > 0) {
            e.setCancelled(true);
            p.sendActionBar(Component.text("Mace ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
            return;
        }
        maceReady.put(p.getUniqueId(), now + 30000);
        p.setCooldown(Material.MACE, 600);
    }

    // ---------- combat timer ----------

    private void tag(Player p, Player other) {
        combat.put(p.getUniqueId(), System.currentTimeMillis() + 30000);
        attackers.put(p.getUniqueId(), other.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Object source = e.getDamager();
        if (source instanceof Projectile shot) source = shot.getShooter();
        if (!(source instanceof Player attacker) || attacker.equals(victim)) return;
        tag(victim, attacker);
        // The attacker is tagged too, but keeps their own last attacker
        combat.put(attacker.getUniqueId(), System.currentTimeMillis() + 30000);
        attackers.putIfAbsent(attacker.getUniqueId(), victim.getUniqueId());
    }

    private void tick() {
        long now = System.currentTimeMillis();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            Long until = combat.get(p.getUniqueId());
            if (until == null) continue;
            if (until <= now) {
                clear(p.getUniqueId());
                p.sendActionBar(Component.text("You are out of combat.", NamedTextColor.GREEN));
            } else {
                p.sendActionBar(Component.text("In combat: " + ((until - now) / 1000 + 1) + "s",
                        NamedTextColor.RED));
            }
        }
    }

    private void clear(UUID id) {
        combat.remove(id);
        attackers.remove(id);
    }

    // Who to credit when a player dies by logging out
    Player lastAttacker(Player p) {
        UUID id = attackers.get(p.getUniqueId());
        return id == null ? null : plugin.getServer().getPlayer(id);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        var reason = e.getReason();
        boolean left = reason == PlayerQuitEvent.QuitReason.DISCONNECTED
                || reason == PlayerQuitEvent.QuitReason.TIMED_OUT;
        if (left && combat.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis()) {
            p.setHealth(0);
            plugin.getServer().broadcast(Component.text(p.getName() + " logged out in combat.",
                    NamedTextColor.RED));
        }
        clear(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) { clear(e.getPlayer().getUniqueId()); }
}
