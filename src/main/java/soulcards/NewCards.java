package soulcards;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.function.IntConsumer;

// BLOOD, TIDE, NATURE, ECHO, TITAN and HUNTER
class NewCards implements Listener {

    private final SoulCards plugin;
    private final NamespacedKey titanKey;
    private final Map<UUID, Long> feast = new HashMap<>();      // BLOOD first move armed until
    private final Map<UUID, Integer> bloodHits = new HashMap<>();
    private final Map<UUID, Location> marks = new HashMap<>();  // ECHO
    private final Map<UUID, Long> markExpires = new HashMap<>();
    private final Map<UUID, Integer> echoes = new HashMap<>();
    private final Map<UUID, Long> echoExpires = new HashMap<>();
    private final Map<UUID, Long> homing = new HashMap<>();     // HUNTER

    NewCards(SoulCards plugin) {
        this.plugin = plugin;
        titanKey = new NamespacedKey(plugin, "titan");
    }

    // ---------- helpers ----------

    private void repeat(int times, long period, IntConsumer step) {
        int[] count = {0};
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            if (count[0] >= times) {
                task.cancel();
                return;
            }
            step.accept(count[0]++);
        }, 0L, period);
    }

    private void later(long ticks, Runnable run) {
        plugin.getServer().getScheduler().runTaskLater(plugin, run, ticks);
    }

    private static boolean alive(Player p) {
        return p.isOnline() && !p.isDead();
    }

    private List<LivingEntity> around(Player owner, Location centre, double radius) {
        return centre.getWorld().getNearbyEntities(centre, radius, radius, radius).stream()
                .filter(t -> t != owner && plugin.isTarget(t, owner))
                .map(t -> (LivingEntity) t).toList();
    }

    private static void dust(Location at, SoulCards.Card card, int count, double spread) {
        at.getWorld().spawnParticle(Particle.DUST, at, count, spread, spread, spread, 0,
                new Particle.DustOptions(Vfx.colour(card), 1.5f));
    }

    private static void circle(Location centre, double radius, SoulCards.Card card) {
        for (int degrees = 0; degrees < 360; degrees += 12) {
            double a = Math.toRadians(degrees);
            dust(centre.clone().add(Math.cos(a) * radius, 0.2, Math.sin(a) * radius), card, 1, 0);
        }
    }

    private static void heal(Player p, double amount) {
        double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
        if (!p.isDead()) p.setHealth(Math.min(max, p.getHealth() + amount));
    }

    private Location lookedAt(Player p, int range) {
        Block b = p.getTargetBlockExact(range);
        if (b != null) return b.getLocation().add(0.5, 1, 0.5);
        plugin.msg(p, "Look at a block within " + range + " blocks.");
        return null;
    }

    private static Vector away(Location from, Location to) {
        Vector v = to.toVector().subtract(from.toVector()).setY(0);
        return v.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : v.normalize();
    }

    // ---------- first moves ----------

    boolean primary(Player p, SoulCards.Card card, int extra) {
        switch (card) {
            case BLOOD -> {
                feast.put(p.getUniqueId(), System.currentTimeMillis() + 8000 + 2000L * extra);
                plugin.msg(p, "Your next hit heals you.");
            }
            case TIDE -> {
                p.setFireTicks(0);
                for (LivingEntity t : around(p, p.getLocation(), 7 + extra)) {
                    t.setFireTicks(0);
                    t.setVelocity(away(p.getLocation(), t.getLocation()).multiply(1.5 + 0.2 * extra).setY(0.5));
                }
                repeat(8, 1, i -> circle(p.getLocation(), 1 + i, card));
            }
            case NATURE -> {
                LivingEntity t = plugin.aimed(p);
                if (t == null) return false;
                root(t, 40 + 10 * extra);
            }
            case ECHO -> decoy(p, 60 + 20 * extra);
            case TITAN -> {
                for (LivingEntity t : around(p, p.getLocation(), 6)) {
                    plugin.strike(t, 4, p);
                    t.setVelocity(new Vector(0, 1.1 + 0.1 * extra, 0));
                }
                circle(p.getLocation(), 3, card);
                circle(p.getLocation(), 6, card);
                p.getWorld().playSound(p.getLocation(), Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.8f);
            }
            case HUNTER -> {
                homing.put(p.getUniqueId(), System.currentTimeMillis() + 15000 + 5000L * extra);
                plugin.msg(p, "Your next arrow will seek its target.");
            }
            default -> { return false; }
        }
        return true;
    }

    private void root(LivingEntity t, int ticks) {
        Location anchor = t.getLocation();
        t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 6));
        repeat(ticks / 2, 2, i -> {
            if (t.isDead() || !t.getWorld().equals(anchor.getWorld())) return;
            dust(t.getLocation().add(0, 0.4, 0), SoulCards.Card.NATURE, 6, 0.3);
            if (t.getLocation().distanceSquared(anchor) > 0.25) {
                Location back = anchor.clone();
                back.setDirection(t.getLocation().getDirection());
                t.teleport(back);
            }
        });
    }

    // A still copy of you while you are hidden
    private void decoy(Player p, int ticks) {
        ArmorStand copy = p.getWorld().spawn(p.getLocation(), ArmorStand.class, a -> {
            a.setPersistent(false);
            a.setMarker(true); // cannot be hit or looted
            a.setGravity(false);
            a.setArms(true);
            a.setBasePlate(false);
            a.customName(Component.text(p.getName()));
            a.setCustomNameVisible(true);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(org.bukkit.inventory.meta.SkullMeta.class, m -> m.setOwningPlayer(p));
            a.getEquipment().setHelmet(head);
            a.getEquipment().setChestplate(copyOf(p.getInventory().getChestplate()));
            a.getEquipment().setLeggings(copyOf(p.getInventory().getLeggings()));
            a.getEquipment().setBoots(copyOf(p.getInventory().getBoots()));
        });
        for (Player other : plugin.getServer().getOnlinePlayers()) {
            if (other != p) other.hideEntity(plugin, p);
        }
        later(ticks, () -> {
            copy.remove();
            plugin.getServer().getOnlinePlayers().forEach(o -> o.showEntity(plugin, p));
        });
    }

    private static ItemStack copyOf(ItemStack item) {
        return item == null ? null : item.clone();
    }

    // ---------- second moves ----------

    boolean secondary(Player p, SoulCards.Card card) {
        switch (card) {
            case BLOOD -> {
                if (p.getHealth() <= 4) {
                    plugin.msg(p, "You need more than 2 hearts.");
                    return false;
                }
                p.setHealth(p.getHealth() - 4);
                p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 120, 1));
            }
            case TIDE -> {
                LivingEntity t = plugin.aimed(p);
                if (t == null) return false;
                t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 3));
                repeat(30, 2, i -> {
                    if (!t.isDead()) dust(t.getLocation().add(0, 1, 0), card, 25, 0.6);
                });
            }
            case NATURE -> {
                Location patch = lookedAt(p, 20);
                if (patch == null) return false;
                Set<LivingEntity> pricked = new HashSet<>();
                repeat(30, 4, i -> {
                    if (!alive(p)) return;
                    circle(patch, 3, card);
                    dust(patch, card, 20, 1.5);
                    for (LivingEntity t : around(p, patch, 3)) {
                        t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20, 1));
                        if (pricked.add(t)) plugin.strike(t, 4, p);
                    }
                });
            }
            case ECHO -> {
                return recall(p);
            }
            case TITAN -> {
                LivingEntity t = plugin.aimed(p);
                if (t == null) return false;
                if (t.getLocation().distanceSquared(p.getLocation()) > 36) {
                    plugin.msg(p, "Get within 6 blocks to grab them.");
                    return false;
                }
                repeat(11, 2, i -> {
                    if (!alive(p) || t.isDead() || !t.getWorld().equals(p.getWorld())) return;
                    if (i < 10) {
                        Location held = p.getLocation().add(0, 2.4, 0);
                        held.setDirection(t.getLocation().getDirection());
                        t.teleport(held);
                        t.setFallDistance(0);
                    } else {
                        t.setVelocity(p.getLocation().getDirection().multiply(1.8).add(new Vector(0, 0.4, 0)));
                    }
                });
            }
            case HUNTER -> {
                Location trap = lookedAt(p, 15);
                if (trap == null) return false;
                boolean[] sprung = {false};
                repeat(150, 4, i -> {
                    if (sprung[0] || !alive(p)) return;
                    if (i % 5 == 0) dust(trap, card, 2, 0.3);
                    for (LivingEntity t : around(p, trap, 1.5)) {
                        sprung[0] = true;
                        t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 2));
                        t.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 160, 0));
                        plugin.strike(t, 4, p);
                        p.playSound(p, Sound.BLOCK_TRIPWIRE_CLICK_ON, 1f, 1f);
                        break;
                    }
                });
            }
            default -> { return false; }
        }
        return true;
    }

    // First press marks the spot (free), a second within 15s returns you to it
    private boolean recall(Player p) {
        UUID id = p.getUniqueId();
        Location mark = marks.get(id);
        if (mark == null || !mark.getWorld().equals(p.getWorld())
                || markExpires.getOrDefault(id, 0L) < System.currentTimeMillis()) {
            marks.put(id, p.getLocation());
            markExpires.put(id, System.currentTimeMillis() + 15000);
            dust(p.getLocation(), SoulCards.Card.ECHO, 40, 0.5);
            plugin.msg(p, "Spot marked. Use again within 15 seconds to return.");
            return false;
        }
        marks.remove(id);
        p.setFallDistance(0);
        p.teleport(mark);
        return true;
    }

    // ---------- ultimates ----------

    boolean special(Player p, SoulCards.Card card) {
        switch (card) {
            case BLOOD -> repeat(3, 20, i -> {
                if (!alive(p)) return;
                for (LivingEntity t : around(p, p.getLocation(), 7)) {
                    plugin.strike(t, 4, p);
                    dust(t.getLocation().add(0, 1, 0), card, 30, 0.4);
                    heal(p, 2);
                }
                circle(p.getLocation(), 7, card);
            });
            case TIDE -> {
                Location centre = lookedAt(p, 25);
                if (centre == null) return false;
                repeat(40, 2, i -> {
                    if (!alive(p)) return;
                    for (int arm = 0; arm < 4; arm++) {
                        for (int r = 1; r <= 8; r++) {
                            double a = i * 0.3 + arm * Math.PI / 2 + r * 0.35;
                            dust(centre.clone().add(Math.cos(a) * r, 0.2, Math.sin(a) * r), card, 1, 0);
                        }
                    }
                    for (LivingEntity t : around(p, centre, 8)) {
                        Vector in = centre.toVector().subtract(t.getLocation().toVector());
                        if (in.lengthSquared() > 1) t.setVelocity(in.normalize().multiply(0.5));
                        t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20, 1));
                    }
                });
            }
            case NATURE -> {
                Location centre = p.getLocation();
                List<LivingEntity> caught = around(p, centre, 6);
                repeat(60, 2, i -> {
                    if (!alive(p) || !p.getWorld().equals(centre.getWorld())) return;
                    circle(centre, 6, card);
                    circle(centre.clone().add(0, 1, 0), 6, card);
                    if (p.getLocation().distanceSquared(centre) <= 36 && i % 10 == 0) heal(p, 2);
                    for (LivingEntity t : caught) {
                        if (t.isDead() || !t.getWorld().equals(centre.getWorld())) continue;
                        if (t.getLocation().distanceSquared(centre) > 30) {
                            t.setVelocity(away(t.getLocation(), centre).multiply(0.7).setY(0.2));
                        }
                    }
                });
            }
            case ECHO -> {
                echoes.put(p.getUniqueId(), 3);
                echoExpires.put(p.getUniqueId(), System.currentTimeMillis() + 15000);
                plugin.msg(p, "Your next 3 hits strike twice.");
            }
            case TITAN -> grow(p);
            case HUNTER -> {
                Location centre = lookedAt(p, 40);
                if (centre == null) return false;
                repeat(30, 2, i -> {
                    if (!alive(p)) return;
                    circle(centre, 4, card);
                    for (int n = 0; n < 3; n++) {
                        Location from = centre.clone().add(Math.random() * 6 - 3, 12, Math.random() * 6 - 3);
                        Arrow arrow = from.getWorld().spawnArrow(from, new Vector(0, -1, 0), 2f, 2f);
                        arrow.setDamage(0); // the damage comes from the volley itself
                        arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
                        later(40, arrow::remove);
                    }
                    if (i % 10 == 5) around(p, centre, 4).forEach(t -> plugin.strike(t, 4, p));
                });
            }
            default -> { return false; }
        }
        return true;
    }

    // TITAN ultimate: double size and 10 extra hearts for 10 seconds
    private void grow(Player p) {
        setModifier(p, Attribute.SCALE, 1);
        setModifier(p, Attribute.MAX_HEALTH, 20);
        heal(p, 20);
        later(200, () -> shrink(p));
    }

    private void shrink(Player p) {
        setModifier(p, Attribute.SCALE, 0);
        setModifier(p, Attribute.MAX_HEALTH, 0);
        double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
        if (p.getHealth() > max) p.setHealth(max);
    }

    // Temporary modifier that is never saved to the player; 0 removes it
    private void setModifier(Player p, Attribute attribute, double amount) {
        AttributeInstance instance = p.getAttribute(attribute);
        if (instance == null) return;
        boolean present = instance.getModifier(titanKey) != null;
        if (amount == 0) {
            if (present) instance.removeModifier(titanKey);
        } else if (!present) {
            instance.addTransientModifier(
                    new AttributeModifier(titanKey, amount, AttributeModifier.Operation.ADD_NUMBER));
        }
    }

    // ---------- passives and hit effects ----------

    // Called once a second; card is null when nothing is equipped
    void passive(Player p, SoulCards.Card card) {
        setModifier(p, Attribute.KNOCKBACK_RESISTANCE, card == SoulCards.Card.TITAN ? 0.6 : 0);
        if (card == null) return;
        switch (card) {
            case TIDE -> {
                if (p.isInWater()) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.DOLPHINS_GRACE, 40, 0, true, false, true));
                }
            }
            case NATURE -> {
                Material under = p.getLocation().subtract(0, 0.2, 0).getBlock().getType();
                if ((under == Material.GRASS_BLOCK || under == Material.MOSS_BLOCK)
                        && p.getPotionEffect(PotionEffectType.REGENERATION) == null) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 0, true, false, true));
                }
            }
            case ECHO -> p.getNearbyEntities(12, 12, 12).forEach(t -> {
                if (t instanceof Player other && other.isSneaking() && plugin.isTarget(other, p)) {
                    other.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 30, 0));
                }
            });
            default -> { }
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onMelee(EntityDamageByEntityEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || plugin.isCardHit(e.getEntity())
                || !(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity t)) return;
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        if (plugin.equipped(p) == SoulCards.Card.BLOOD && bloodHits.merge(id, 1, Integer::sum) % 4 == 0) {
            heal(p, 1);
        }
        Long armed = feast.remove(id);
        if (armed != null && armed > now) heal(p, 4);
        int left = echoes.getOrDefault(id, 0);
        if (left > 0 && echoExpires.getOrDefault(id, 0L) > now) {
            echoes.put(id, left - 1);
            double damage = e.getDamage();
            later(6, () -> {
                if (alive(p) && !t.isDead()) plugin.strike(t, damage, p);
            });
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onArrowHit(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof AbstractArrow arrow && arrow.getShooter() instanceof Player p
                && e.getEntity() instanceof Player victim && victim != p
                && plugin.equipped(p) == SoulCards.Card.HUNTER) {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || !(e.getProjectile() instanceof AbstractArrow arrow)) return;
        Long armed = homing.remove(p.getUniqueId());
        if (armed == null || armed < System.currentTimeMillis()) return;
        repeat(60, 1, i -> {
            if (!arrow.isValid() || arrow.isInBlock()) return;
            dust(arrow.getLocation(), SoulCards.Card.HUNTER, 2, 0);
            around(p, arrow.getLocation(), 10).stream()
                    .min(Comparator.comparingDouble(t -> t.getLocation().distanceSquared(arrow.getLocation())))
                    .ifPresent(t -> {
                        Vector to = t.getEyeLocation().toVector().subtract(arrow.getLocation().toVector());
                        double speed = arrow.getVelocity().length();
                        if (to.lengthSquared() > 0.01) arrow.setVelocity(to.normalize().multiply(speed));
                    });
        });
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        feast.remove(id);
        echoes.remove(id);
        marks.remove(id);
        homing.remove(id);
        shrink(e.getPlayer());
    }
}
