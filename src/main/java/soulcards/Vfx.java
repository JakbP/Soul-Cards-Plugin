package soulcards;

import org.bukkit.*;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.function.IntConsumer;

// Particle and sound effects only, nothing here changes gameplay
class Vfx {

    private final Plugin plugin;

    Vfx(Plugin plugin) { this.plugin = plugin; }

    private static Color colour(SoulCards.Card card) {
        return switch (card) {
            case DASH -> Color.fromRGB(230, 245, 255);
            case GRAPPLE -> Color.fromRGB(190, 140, 80);
            case WALL -> Color.fromRGB(110, 90, 160);
            case FROST -> Color.fromRGB(120, 210, 255);
            case PULSE -> Color.fromRGB(60, 255, 220);
            case VANISH -> Color.fromRGB(90, 90, 100);
            case STRENGTH -> Color.fromRGB(220, 30, 30);
            case INFERNO -> Color.fromRGB(255, 120, 0);
            case GRAVITY -> Color.fromRGB(150, 40, 220);
            case MIRROR -> Color.fromRGB(200, 220, 230);
            case THIEF -> Color.fromRGB(40, 170, 90);
            case TIME -> Color.fromRGB(255, 210, 60);
            case STORM -> Color.fromRGB(255, 255, 120);
        };
    }

    private static Particle accent(SoulCards.Card card) {
        return switch (card) {
            case DASH -> Particle.CLOUD;
            case GRAPPLE -> Particle.CRIT;
            case WALL, MIRROR -> Particle.END_ROD;
            case FROST -> Particle.SNOWFLAKE;
            case PULSE -> Particle.ELECTRIC_SPARK;
            case VANISH -> Particle.LARGE_SMOKE;
            case STRENGTH -> Particle.LAVA;
            case INFERNO -> Particle.FLAME;
            case GRAVITY -> Particle.REVERSE_PORTAL;
            case THIEF -> Particle.SOUL;
            case TIME -> Particle.WAX_ON;
            case STORM -> Particle.ELECTRIC_SPARK;
        };
    }

    // Runs one frame per tick
    private void animate(int frames, IntConsumer frame) {
        int[] now = {0};
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            frame.accept(now[0]);
            if (++now[0] >= frames) task.cancel();
        }, 0L, 1L);
    }

    private void dust(Location at, Color colour, float size) {
        at.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0,
                new Particle.DustOptions(colour, size));
    }

    private void circle(Location centre, double radius, Color colour, float size) {
        int points = (int) Math.max(12, radius * 10);
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            dust(centre.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius), colour, size);
        }
    }

    private void shockwave(Location centre, double radius, Color colour) {
        animate(8, f -> circle(centre, radius * (f + 1) / 8.0, colour, 1.4f));
    }

    private void helix(Location base, Color colour, double height) {
        animate(16, f -> {
            double y = height * f / 16.0;
            double a = f * 0.6;
            for (int strand = 0; strand < 2; strand++) {
                double angle = a + strand * Math.PI;
                dust(base.clone().add(Math.cos(angle) * 0.9, y, Math.sin(angle) * 0.9), colour, 1.2f);
            }
        });
    }

    private void beam(Location from, Location to, Color colour) {
        if (!from.getWorld().equals(to.getWorld())) return;
        double length = from.distance(to);
        for (double d = 0.8; d < length; d += 0.4) {
            Location point = from.clone().add(to.toVector().subtract(from.toVector()).multiply(d / length));
            dust(point, colour, 0.9f);
        }
    }

    // Follows a moving player for a moment
    private void trail(Player p, SoulCards.Card card) {
        animate(12, f -> {
            if (!p.isOnline() || p.isDead()) return;
            Location at = p.getLocation().add(0, 0.8, 0);
            at.getWorld().spawnParticle(accent(card), at, 4, 0.2, 0.3, 0.2, 0.01);
            dust(at, colour(card), 1.6f);
        });
    }

    void primary(Player p, SoulCards.Card card) {
        Location feet = p.getLocation().add(0, 0.1, 0);
        // No lingering effect for VANISH, it would give the player away
        if (card == SoulCards.Card.VANISH) {
            shockwave(feet, 1.5, colour(card));
            return;
        }
        boolean area = card == SoulCards.Card.FROST || card == SoulCards.Card.PULSE;
        shockwave(feet, area ? 6 : 2, colour(card));
        helix(feet, colour(card), 2.2);
        if (card == SoulCards.Card.DASH || card == SoulCards.Card.GRAPPLE) trail(p, card);
        if (card == SoulCards.Card.GRAVITY) {
            animate(10, f -> circle(feet, 7 * (10 - f) / 10.0, colour(card), 1.2f));
        }
    }

    // from and target are taken before the ability moves anyone
    void secondary(Player p, SoulCards.Card card, Location from, Entity target) {
        Location feet = p.getLocation().add(0, 0.1, 0);
        boolean aimed = card == SoulCards.Card.GRAPPLE || card == SoulCards.Card.FROST
                || card == SoulCards.Card.VANISH || card == SoulCards.Card.THIEF;
        if (aimed && target instanceof LivingEntity t) {
            Location middle = t.getLocation().add(0, 1, 0);
            beam(from, middle, colour(card));
            middle.getWorld().spawnParticle(accent(card), middle, 25, 0.4, 0.6, 0.4, 0.05);
            return;
        }
        boolean area = card == SoulCards.Card.PULSE || card == SoulCards.Card.STRENGTH
                || card == SoulCards.Card.INFERNO || card == SoulCards.Card.STORM;
        shockwave(feet, area ? 6 : card == SoulCards.Card.GRAVITY ? 10 : 1.8, colour(card));
        if (card == SoulCards.Card.DASH) trail(p, card);
    }

    void special(Player p, SoulCards.Card card) {
        Location feet = p.getLocation().add(0, 0.1, 0);
        World w = feet.getWorld();
        double radius = switch (card) {
            case GRAPPLE -> 12;
            case FROST, STORM -> 10;
            case INFERNO, TIME -> 8;
            case PULSE -> 7;
            default -> 3;
        };
        shockwave(feet, radius, colour(card));
        helix(feet, colour(card), 3.5);
        animate(10, f -> {
            Location point = feet.clone().add(0, f * 0.6, 0);
            w.spawnParticle(accent(card), point, 8, 0.15, 0.2, 0.15, 0.02);
        });
        if (card == SoulCards.Card.DASH) trail(p, card);
    }

    // Two spinning arms closing in on the black hole
    void blackHole(Location centre, int pulse) {
        for (int i = 0; i < 16; i++) {
            double radius = 3.5 * (16 - i) / 16.0;
            double a = i * 0.45 + pulse * 0.8;
            for (int arm = 0; arm < 2; arm++) {
                double angle = a + arm * Math.PI;
                dust(centre.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius),
                        colour(SoulCards.Card.GRAVITY), 1.5f);
            }
        }
    }

    void maceHit(LivingEntity victim, boolean smash) {
        Location at = victim.getLocation().add(0, 1, 0);
        World w = at.getWorld();
        w.spawnParticle(Particle.CRIT, at, 30, 0.3, 0.5, 0.3, 0.3);
        w.spawnParticle(Particle.ELECTRIC_SPARK, at, 20, 0.3, 0.4, 0.3, 0.2);
        shockwave(victim.getLocation().add(0, 0.1, 0), smash ? 4 : 1.8, Color.fromRGB(180, 180, 200));
        if (smash) {
            w.spawnParticle(Particle.EXPLOSION, at, 3, 0.6, 0.2, 0.6, 0);
            w.playSound(at, Sound.BLOCK_ANVIL_LAND, 0.7f, 0.6f);
        }
    }

    void maceReady(Player p) {
        p.spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 15, 0.4, 0.5, 0.4, 0.03);
        p.playSound(p, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.5f);
    }
}
