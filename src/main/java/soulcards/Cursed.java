package soulcards;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// Cursed cards: GLASS, BERSERK and VOID. Strong, but each one hurts you too
class Cursed implements Listener {

    private final SoulCards plugin;
    private final NamespacedKey voidKey;
    private final Map<UUID, Long> shattered = new HashMap<>(); // GLASS ultimate until

    Cursed(SoulCards plugin) {
        this.plugin = plugin;
        voidKey = new NamespacedKey(plugin, "void_curse");
    }

    private static void effect(LivingEntity t, PotionEffectType type, int ticks, int amplifier) {
        t.addPotionEffect(new PotionEffect(type, ticks, amplifier));
    }

    private boolean pay(Player p, double health) {
        if (p.getHealth() <= health) {
            plugin.msg(p, "You don't have enough health.");
            return false;
        }
        p.setHealth(p.getHealth() - health);
        return true;
    }

    boolean primary(Player p, SoulCards.Card card) {
        switch (card) {
            case GLASS -> {
                if (!pay(p, 2)) return false;
                for (var t : p.getNearbyEntities(5, 5, 5)) {
                    if (plugin.isTarget(t, p)) plugin.strike((LivingEntity) t, 4, p);
                }
            }
            case BERSERK -> p.setVelocity(p.getLocation().getDirection().multiply(1.4).setY(0.6));
            case VOID -> {
                Location to = p.getLocation();
                Vector step = to.getDirection().setY(0);
                if (step.lengthSquared() < 0.01) return false;
                step.normalize();
                for (int i = 0; i < 8; i++) {
                    Location next = to.clone().add(step);
                    if (!next.getBlock().isPassable() || !next.clone().add(0, 1, 0).getBlock().isPassable()) break;
                    to = next;
                }
                p.teleport(to);
            }
            default -> { return false; }
        }
        return true;
    }

    boolean secondary(Player p, SoulCards.Card card) {
        switch (card) {
            case GLASS -> effect(p, PotionEffectType.SPEED, 100, 2);
            case BERSERK -> {
                if (!pay(p, 2)) return false;
                effect(p, PotionEffectType.SPEED, 120, 1);
                effect(p, PotionEffectType.STRENGTH, 120, 0);
            }
            case VOID -> {
                LivingEntity t = plugin.aimed(p);
                if (t == null) return false;
                effect(t, PotionEffectType.BLINDNESS, 60, 0);
                effect(p, PotionEffectType.DARKNESS, 40, 0);
            }
            default -> { return false; }
        }
        return true;
    }

    boolean special(Player p, SoulCards.Card card) {
        switch (card) {
            case GLASS -> shattered.put(p.getUniqueId(), System.currentTimeMillis() + 8000);
            case BERSERK -> {
                effect(p, PotionEffectType.STRENGTH, 120, 2);
                // The crash afterwards
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (!p.isOnline() || p.isDead()) return;
                    effect(p, PotionEffectType.WEAKNESS, 120, 0);
                    effect(p, PotionEffectType.SLOWNESS, 120, 1);
                }, 120L);
            }
            case VOID -> {
                for (var t : p.getNearbyEntities(7, 7, 7)) {
                    if (plugin.isTarget(t, p)) effect((LivingEntity) t, PotionEffectType.WITHER, 120, 1);
                }
                effect(p, PotionEffectType.WITHER, 60, 0);
            }
            default -> { return false; }
        }
        return true;
    }

    // Called once a second; card is null when nothing is equipped
    void passive(Player p, SoulCards.Card card) {
        AttributeInstance health = p.getAttribute(Attribute.MAX_HEALTH);
        boolean cursed = health.getModifier(voidKey) != null;
        if (card == SoulCards.Card.VOID) {
            if (!cursed) health.addTransientModifier(
                    new AttributeModifier(voidKey, -6, AttributeModifier.Operation.ADD_NUMBER));
            if (p.getHealth() > health.getValue()) p.setHealth(health.getValue());
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 1, true, false, true));
        } else if (cursed) {
            health.removeModifier(voidKey);
        }
        if (card == SoulCards.Card.BERSERK && p.getHealth() <= 10) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 40, 0, true, false, true));
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        long now = System.currentTimeMillis();
        if (e instanceof EntityDamageByEntityEvent hit && hit.getDamager() instanceof Player p
                && e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && !plugin.isCardHit(e.getEntity()) && plugin.equipped(p) == SoulCards.Card.GLASS) {
            e.setDamage(e.getDamage() * (shattered.getOrDefault(p.getUniqueId(), 0L) > now ? 2 : 1.3));
        }
        if (e.getEntity() instanceof Player victim && plugin.equipped(victim) == SoulCards.Card.GLASS) {
            e.setDamage(e.getDamage() * (shattered.getOrDefault(victim.getUniqueId(), 0L) > now ? 2 : 1.3));
        }
    }

    // BERSERK's curse: food does not heal you
    @EventHandler(ignoreCancelled = true)
    public void onRegain(EntityRegainHealthEvent e) {
        if (e.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                && e.getEntity() instanceof Player p && plugin.equipped(p) == SoulCards.Card.BERSERK) {
            e.setCancelled(true);
        }
    }
}
