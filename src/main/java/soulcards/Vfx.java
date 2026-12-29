package soulcards;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.function.IntConsumer;

// Coloured, shaped particle effects for the cards
final class Vfx {

    private Vfx() { }

    static Color colour(SoulCards.Card card) {
        return switch (card) {
            case DASH -> Color.fromRGB(235, 245, 255);
            case GRAPPLE -> Color.fromRGB(150, 100, 60);
            case WALL -> Color.fromRGB(120, 90, 160);
            case FROST -> Color.fromRGB(110, 210, 255);
            case PULSE -> Color.fromRGB(40, 220, 190);
            case VANISH -> Color.fromRGB(70, 70, 80);
            case STRENGTH -> Color.fromRGB(220, 30, 40);
            case INFERNO -> Color.fromRGB(255, 120, 20);
            case GRAVITY -> Color.fromRGB(150, 40, 230);
            case MIRROR -> Color.fromRGB(200, 230, 235);
            case THIEF -> Color.fromRGB(60, 160, 70);
            case TIME -> Color.fromRGB(245, 200, 60);
            case STORM -> Color.fromRGB(255, 250, 120);
        };
    }

    private static void dot(Location at, Color colour) {
        at.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0,
                new Particle.DustOptions(colour, 1.2f));
    }

    // Runs a drawing step every other tick, a set number of times
    private static void animate(SoulCards plugin, Player p, int steps, IntConsumer draw) {
        int[] step = {0};
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            if (step[0] >= steps || !p.isOnline() || p.isDead()) {
                task.cancel();
                return;
            }
            draw.accept(step[0]++);
        }, 0L, 2L);
    }

    private static void ring(Location centre, double radius, Color colour) {
        for (int degrees = 0; degrees < 360; degrees += 12) {
            double angle = Math.toRadians(degrees);
            dot(centre.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius), colour);
        }
    }

    // Two strands winding up the player, used by every card
    static void spiral(SoulCards plugin, Player p, SoulCards.Card card) {
        Color colour = colour(card);
        animate(plugin, p, 8, step -> {
            for (int strand = 0; strand < 2; strand++) {
                double angle = step * 0.9 + strand * Math.PI;
                dot(p.getLocation().add(Math.cos(angle), step * 0.28, Math.sin(angle)), colour);
            }
        });
    }

    static void cast(SoulCards plugin, Player p, SoulCards.Card card) {
        Color colour = colour(card);
        spiral(plugin, p, card);
        switch (card) {
            case DASH -> animate(plugin, p, 10, step -> p.getWorld().spawnParticle(Particle.DUST,
                    p.getLocation().add(0, 1, 0), 12, 0.25, 0.5, 0.25, 0,
                    new Particle.DustOptions(colour, 1.4f)));
            case GRAPPLE -> {
                Block target = p.getTargetBlockExact(60);
                if (target == null) return;
                Location from = p.getEyeLocation().subtract(0, 0.4, 0);
                Vector line = target.getLocation().add(0.5, 0.5, 0.5).toVector().subtract(from.toVector());
                for (double d = 0; d < line.length(); d += 0.5) {
                    dot(from.clone().add(line.clone().normalize().multiply(d)), colour);
                }
            }
            case GRAVITY -> animate(plugin, p, 10, step ->
                    ring(p.getLocation().add(0, 0.2, 0), Math.max(0.5, 5 - step * 0.5), colour));
            case MIRROR -> animate(plugin, p, 50, step -> {
                for (int side = 0; side < 3; side++) {
                    double angle = step * 0.35 + side * Math.PI * 2 / 3;
                    dot(p.getLocation().add(Math.cos(angle) * 0.9, 1, Math.sin(angle) * 0.9), colour);
                }
            });
            case TIME -> animate(plugin, p, 12, step -> {
                Location centre = p.getLocation().add(0, 0.1, 0);
                ring(centre, 1.8, colour);
                double angle = step * Math.PI / 6;
                for (double r = 0.2; r < 1.6; r += 0.2) {
                    dot(centre.clone().add(Math.cos(angle) * r, 0, Math.sin(angle) * r), colour);
                }
            });
            case STRENGTH, INFERNO -> animate(plugin, p, 15, step -> p.getWorld().spawnParticle(
                    Particle.FLAME, p.getLocation().add(0, 0.2, 0), 4, 0.4, 0.1, 0.4, 0.02));
            default -> ring(p.getLocation().add(0, 0.2, 0), 1.5, colour);
        }
    }

    // A widening shockwave for level 4 special moves
    static void special(SoulCards plugin, Player p, SoulCards.Card card) {
        Color colour = colour(card);
        Location centre = p.getLocation().add(0, 0.2, 0);
        spiral(plugin, p, card);
        animate(plugin, p, 8, step -> ring(centre, 1 + step, colour));
    }

    // Tall beam, visible from far away, over someone performing a ritual
    static void beam(Player p, SoulCards.Card card) {
        Particle.DustOptions dust = new Particle.DustOptions(colour(card), 3f);
        for (int height = 3; height <= 40; height++) {
            p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, height, 0),
                    2, 0.1, 0.3, 0.1, 0, dust, true);
        }
    }
}
