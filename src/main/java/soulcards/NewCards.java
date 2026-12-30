package soulcards;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.function.IntConsumer;

// BLOOD, VENOM, TIDE and QUAKE: abilities, passives and VFX
class NewCards implements Listener {

    private final SoulCards plugin;
    private final Map<UUID, Long> leechReady = new HashMap<>();

    NewCards(SoulCards plugin) {
        this.plugin = plugin;
    }

    // ---------- first abilities ----------

    boolean cast(Player p, SoulCards.Card card, int extra) {
        switch (card) {
            case BLOOD -> {
                List<LivingEntity> targets = plugin.within(p, 6);
                if (targets.isEmpty()) return none(p, "Nothing close enough to drain.");
                targets.forEach(t -> {
                    plugin.strike(t, 4 + extra, p);
                    stream(t, p, card);
                });
                heal(p, Math.min(8, 2 * targets.size()));
                sound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1.2f);
            }
            case VENOM -> spit(p, extra);
            case TIDE -> wave(p, extra);
            case QUAKE -> {
                shockwave(p, p.getLocation(), 6);
                plugin.within(p, 6).forEach(t -> {
                    plugin.strike(t, 4 + extra, p);
                    t.setVelocity(new Vector(0, 0.8 + 0.15 * extra, 0));
                });
                sound(p.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 0.6f);
            }
            default -> { return false; }
        }
        return true;
    }

    // ---------- second abilities ----------

    boolean secondary(Player p, SoulCards.Card card) {
        switch (card) {
            case BLOOD -> {
                LivingEntity t = plugin.aimed(p);
                if (t == null) return false;
                plugin.buff(t, PotionEffectType.WITHER, 80, 1);
                plugin.buff(t, PotionEffectType.GLOWING, 80, 0);
                run(p, 40, step -> {
                    if (!t.isValid() || t.isDead()) return;
                    double angle = step * 0.6;
                    dust(t.getLocation().add(Math.cos(angle) * 0.8, 2 - (step % 10) * 0.2,
                            Math.sin(angle) * 0.8), card, 1.3f);
                    t.getWorld().spawnParticle(Particle.DAMAGE_INDICATOR, t.getLocation().add(0, 1, 0),
                            1, 0.2, 0.3, 0.2, 0);
                });
            }
            case VENOM -> {
                Location centre = p.getLocation();
                sound(centre, Sound.BLOCK_SLIME_BLOCK_BREAK, 0.7f);
                run(p, 50, step -> {
                    World w = centre.getWorld();
                    w.spawnParticle(Particle.DUST, centre.clone().add(0, 0.6, 0), 30, 2, 0.5, 2, 0,
                            new Particle.DustOptions(Vfx.colour(card), 2f));
                    w.spawnParticle(Particle.ITEM_SLIME, centre.clone().add(0, 0.2, 0), 6, 2, 0.1, 2, 0);
                    ring(centre.clone().add(0, 0.1, 0), 4, card);
                    if (step % 10 != 0) return;
                    for (LivingEntity t : around(p, centre, 4)) {
                        plugin.buff(t, PotionEffectType.POISON, 40, 0);
                        plugin.buff(t, PotionEffectType.SLOWNESS, 30, 1);
                    }
                });
            }
            case TIDE -> {
                p.setVelocity(p.getLocation().getDirection().multiply(1.8).add(new Vector(0, 0.3, 0)));
                plugin.buff(p, PotionEffectType.SLOW_FALLING, 60, 0);
                sound(p.getLocation(), Sound.ITEM_TRIDENT_RIPTIDE_3, 1f);
                run(p, 10, step -> {
                    for (int strand = 0; strand < 2; strand++) {
                        double angle = step * 1.2 + strand * Math.PI;
                        dust(p.getLocation().add(Math.cos(angle), 1 + Math.sin(angle), Math.sin(angle)),
                                card, 1.5f);
                    }
                    p.getWorld().spawnParticle(Particle.SPLASH, p.getLocation().add(0, 1, 0),
                            25, 0.4, 0.4, 0.4, 0);
                });
            }
            case QUAKE -> fissure(p);
            default -> { return false; }
        }
        return true;
    }

    // ---------- level 4 special moves ----------

    boolean special(Player p, SoulCards.Card card) {
        switch (card) {
            case BLOOD -> {
                List<LivingEntity> targets = plugin.within(p, 8);
                targets.forEach(t -> {
                    plugin.strike(t, 8, p);
                    stream(t, p, card);
                });
                heal(p, Math.min(12, 3 * targets.size()));
                plugin.buff(p, PotionEffectType.REGENERATION, 100, 1);
                // A red moon that hangs overhead, raining drops
                run(p, 30, step -> {
                    Location moon = p.getLocation().add(0, 4.5, 0);
                    for (int i = 0; i < 40; i++) {
                        double y = 1 - (i / 39.0) * 2;
                        double r = Math.sqrt(1 - y * y);
                        double angle = i * 2.4 + step * 0.2;
                        dust(moon.clone().add(Math.cos(angle) * r, y, Math.sin(angle) * r), card, 1.6f);
                    }
                    moon.getWorld().spawnParticle(Particle.FALLING_DUST, moon, 8, 3, 0.2, 3, 0,
                            Material.REDSTONE_BLOCK.createBlockData());
                });
            }
            case VENOM -> {
                plugin.within(p, 10).forEach(t -> {
                    plugin.strike(t, 4, p);
                    plugin.buff(t, PotionEffectType.WITHER, 100, 0);
                    plugin.buff(t, PotionEffectType.NAUSEA, 160, 0);
                    plugin.buff(t, PotionEffectType.SLOWNESS, 100, 1);
                });
                Location centre = p.getLocation();
                run(p, 20, step -> {
                    ring(centre.clone().add(0, 0.2, 0), 0.5 + step * 0.5, card);
                    ring(centre.clone().add(0, 0.8 + Math.sin(step * 0.6) * 0.5, 0), step * 0.5, card);
                    centre.getWorld().spawnParticle(Particle.SQUID_INK, centre.clone().add(0, 0.5, 0),
                            10, step * 0.25, 0.2, step * 0.25, 0);
                });
            }
            case TIDE -> whirlpool(p);
            case QUAKE -> {
                for (int wave = 0; wave < 3; wave++) {
                    int radius = 4 + wave * 3;
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                        if (!p.isOnline() || p.isDead()) return;
                        shockwave(p, p.getLocation(), radius);
                        sound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.6f);
                        plugin.within(p, radius).forEach(t -> {
                            plugin.strike(t, 5, p);
                            t.setVelocity(new Vector(0, 0.9, 0));
                        });
                    }, wave * 12L);
                }
            }
            default -> { return false; }
        }
        return true;
    }

    // ---------- moves ----------

    // A glob of venom that flies forward and bursts on the first thing it meets
    private void spit(Player p, int extra) {
        Location at = p.getEyeLocation();
        Vector step = at.getDirection();
        sound(at, Sound.ENTITY_LLAMA_SPIT, 0.8f);
        int[] travelled = {0};
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            for (int i = 0; i < 2; i++) {
                at.add(step);
                travelled[0]++;
                for (int strand = 0; strand < 2; strand++) {
                    double angle = travelled[0] * 0.9 + strand * Math.PI;
                    dust(at.clone().add(Math.cos(angle) * 0.3, Math.sin(angle) * 0.3,
                            Math.sin(angle + 1.5) * 0.3), SoulCards.Card.VENOM, 1.3f);
                }
                dust(at, SoulCards.Card.VENOM, 2f);
                List<LivingEntity> hit = around(p, at, 1.2);
                boolean done = !hit.isEmpty() || !at.getBlock().isPassable()
                        || travelled[0] >= 20 + 4 * extra || !p.isOnline();
                if (!done) continue;
                at.getWorld().spawnParticle(Particle.ITEM_SLIME, at, 40, 0.6, 0.6, 0.6, 0);
                sound(at, Sound.BLOCK_SLIME_BLOCK_BREAK, 1f);
                if (p.isOnline()) {
                    hit.forEach(t -> {
                        plugin.strike(t, 4 + extra, p);
                        plugin.buff(t, PotionEffectType.POISON, 100 + 20 * extra, 1);
                    });
                }
                task.cancel();
                return;
            }
        }, 0L, 1L);
    }

    // A wall of water that rolls forward, carrying enemies with it
    private void wave(Player p, int extra) {
        Vector forward = p.getLocation().getDirection().setY(0);
        if (forward.lengthSquared() < 0.01) forward = new Vector(1, 0, 0);
        forward.normalize();
        Vector push = forward.clone();
        Vector side = new Vector(-push.getZ(), 0, push.getX());
        Location start = p.getLocation();
        Set<LivingEntity> hit = new HashSet<>();
        sound(start, Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 0.8f);
        run(p, 10 + 2 * extra, step -> {
            Location front = start.clone().add(push.clone().multiply(step + 1));
            for (double x = -2.5; x <= 2.5; x += 0.5) {
                double height = 1.8 - Math.abs(x) * 0.35;
                Location base = front.clone().add(side.clone().multiply(x));
                for (double y = 0.1; y < height; y += 0.4) {
                    dust(base.clone().add(0, y, 0), SoulCards.Card.TIDE, 1.4f);
                }
                base.getWorld().spawnParticle(Particle.SPLASH, base.add(0, height, 0), 4, 0.2, 0.1, 0.2, 0);
            }
            for (LivingEntity t : around(p, front.add(0, 1, 0), 2.5)) {
                if (!hit.add(t)) continue;
                plugin.strike(t, 4 + extra, p);
                t.setVelocity(push.clone().multiply(1.4).setY(0.5));
            }
        });
    }

    // Spins everyone nearby around the caster for 4 seconds
    private void whirlpool(Player p) {
        Location centre = p.getLocation();
        sound(centre, Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 0.5f);
        run(p, 40, step -> {
            for (int arm = 0; arm < 4; arm++) {
                for (double r = 1; r <= 8; r += 0.7) {
                    double angle = arm * Math.PI / 2 + step * 0.35 - r * 0.45;
                    dust(centre.clone().add(Math.cos(angle) * r, 0.2 + r * 0.08, Math.sin(angle) * r),
                            SoulCards.Card.TIDE, 1.3f);
                }
            }
            centre.getWorld().spawnParticle(Particle.BUBBLE_POP, centre.clone().add(0, 1, 0),
                    20, 1.5, 1, 1.5, 0);
            for (LivingEntity t : around(p, centre, 8)) {
                Vector in = centre.toVector().subtract(t.getLocation().toVector()).setY(0);
                if (in.lengthSquared() < 1) continue;
                in.normalize();
                Vector spin = new Vector(-in.getZ(), 0, in.getX());
                t.setVelocity(in.multiply(0.25).add(spin.multiply(0.55)).setY(0.1));
                if (step % 10 == 0) plugin.strike(t, 3, p);
            }
        });
    }

    // A crack that races along the ground
    private void fissure(Player p) {
        Vector forward = p.getLocation().getDirection().setY(0);
        if (forward.lengthSquared() < 0.01) forward = new Vector(1, 0, 0);
        forward.normalize();
        Vector ahead = forward.clone();
        Location start = p.getLocation();
        Set<LivingEntity> hit = new HashSet<>();
        run(p, 12, step -> {
            Location point = start.clone().add(ahead.clone().multiply(step + 1));
            BlockData ground = ground(point);
            point.getWorld().spawnParticle(Particle.BLOCK, point.clone().add(0, 0.2, 0),
                    30, 0.3, 0.2, 0.3, 0, ground);
            point.getWorld().spawnParticle(Particle.DUST_PILLAR, point, 15, 0.2, 0, 0.2, 0, ground);
            dust(point.clone().add(0, 0.6, 0), SoulCards.Card.QUAKE, 2f);
            sound(point, Sound.BLOCK_ANVIL_LAND, 0.5f);
            for (LivingEntity t : around(p, point.add(0, 1, 0), 1.5)) {
                if (!hit.add(t)) continue;
                plugin.strike(t, 5, p);
                plugin.buff(t, PotionEffectType.SLOWNESS, 60, 2);
            }
        });
    }

    // ---------- passives ----------

    String passiveText(SoulCards.Card card) {
        return switch (card) {
            case BLOOD -> "Melee hits heal half a heart";
            case VENOM -> "Immune to poison";
            case TIDE -> "Dolphin's Grace";
            case QUAKE -> "Resistance I while sneaking";
            default -> "";
        };
    }

    // Runs before the card damage handler, so card moves can be told apart
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onLeech(EntityDamageByEntityEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity)) return;
        if (plugin.isCardHit(e.getEntity()) || plugin.equipped(p) != SoulCards.Card.BLOOD) return;
        long now = System.currentTimeMillis();
        if (leechReady.getOrDefault(p.getUniqueId(), 0L) > now) return;
        leechReady.put(p.getUniqueId(), now + 1000);
        heal(p, 1);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPoison(EntityPotionEffectEvent e) {
        if (e.getEntity() instanceof Player p && e.getNewEffect() != null
                && e.getNewEffect().getType().equals(PotionEffectType.POISON)
                && plugin.equipped(p) == SoulCards.Card.VENOM) {
            e.setCancelled(true);
        }
    }

    // ---------- helpers ----------

    private boolean none(Player p, String text) {
        p.sendMessage(net.kyori.adventure.text.Component.text("[Soul] " + text,
                net.kyori.adventure.text.format.NamedTextColor.LIGHT_PURPLE));
        return false;
    }

    private void heal(Player p, double amount) {
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        if (p.isDead() || max == null) return;
        p.setHealth(Math.min(max.getValue(), p.getHealth() + amount));
        p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 2.2, 0), 3, 0.3, 0.2, 0.3, 0);
    }

    // Enemies close to a point, never the caster
    private List<LivingEntity> around(Player p, Location at, double radius) {
        return at.getWorld().getNearbyEntities(at, radius, radius, radius).stream()
                .filter(t -> t != p && plugin.isTarget(t)).map(t -> (LivingEntity) t).toList();
    }

    // Drops of colour travelling from the target into the caster
    private void stream(LivingEntity from, Player to, SoulCards.Card card) {
        Location start = from.getLocation().add(0, 1, 0);
        run(to, 10, step -> {
            if (!start.getWorld().equals(to.getWorld())) return;
            Vector line = to.getLocation().add(0, 1, 0).toVector().subtract(start.toVector());
            for (int i = 0; i < 4; i++) {
                double part = Math.min(1, (step + i * 0.25) / 10.0);
                Location at = start.clone().add(line.clone().multiply(part));
                dust(at.add(0, Math.sin(part * Math.PI), 0), card, 1.4f);
            }
        });
    }

    private void shockwave(Player p, Location centre, int radius) {
        BlockData ground = ground(centre);
        run(p, radius, step -> {
            for (int degrees = 0; degrees < 360; degrees += 15) {
                double angle = Math.toRadians(degrees);
                Location at = centre.clone().add(Math.cos(angle) * (step + 1), 0.2,
                        Math.sin(angle) * (step + 1));
                at.getWorld().spawnParticle(Particle.BLOCK, at, 6, 0.2, 0.2, 0.2, 0, ground);
                dust(at, SoulCards.Card.QUAKE, 1.5f);
            }
        });
    }

    // The block underfoot, or dirt when in the air
    private BlockData ground(Location at) {
        var block = at.clone().add(0, -0.5, 0).getBlock();
        return block.getType().isAir() ? Material.DIRT.createBlockData() : block.getBlockData();
    }

    private void ring(Location centre, double radius, SoulCards.Card card) {
        for (int degrees = 0; degrees < 360; degrees += 15) {
            double angle = Math.toRadians(degrees);
            dust(centre.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius), card, 1.3f);
        }
    }

    private void dust(Location at, SoulCards.Card card, float size) {
        at.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0,
                new Particle.DustOptions(Vfx.colour(card), size));
    }

    private void sound(Location at, Sound sound, float pitch) {
        at.getWorld().playSound(at, sound, 1f, pitch);
    }

    // Every other tick, stopping if the caster dies or leaves
    private void run(Player p, int steps, IntConsumer draw) {
        int[] step = {0};
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            if (step[0] >= steps || !p.isOnline() || p.isDead()) {
                task.cancel();
                return;
            }
            draw.accept(step[0]++);
        }, 0L, 2L);
    }
}
