package soulcards;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.util.*;

// Upgrades happen at altars: survive with your location shown to everyone
public class Altars implements Listener {

    private static class Ritual {
        SoulCards.Card card;
        int target;
        int total;
        int left;
        BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
    }

    private final SoulCards plugin;
    private final File file;
    private final YamlConfiguration saved;
    private final List<Location> altars = new ArrayList<>();
    private final Map<UUID, Ritual> rituals = new HashMap<>();
    private final Map<Location, List<BlockDisplay>> beams = new HashMap<>();

    Altars(SoulCards plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "altars.yml");
        saved = YamlConfiguration.loadConfiguration(file);
        for (Object entry : saved.getList("altars", List.of())) {
            if (entry instanceof Location at) altars.add(at);
        }
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    private void save() {
        saved.set("altars", altars);
        try {
            saved.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save altars.yml: " + e.getMessage());
        }
    }

    private static Component text(String message, NamedTextColor colour) {
        return Component.text(message, colour);
    }

    private static String where(Location at) {
        return at.getBlockX() + ", " + at.getBlockY() + ", " + at.getBlockZ()
                + " (" + at.getWorld().getName() + ")";
    }

    private Location near(Location from) {
        for (Location altar : altars) {
            if (altar.getWorld() != null && altar.getWorld().equals(from.getWorld())
                    && altar.distanceSquared(from) <= 25) return altar;
        }
        return null;
    }

    // ---------- beams ----------

    // A solid core inside a see-through yellow shell
    private void showBeam(Location altar) {
        List<BlockDisplay> beam = beams.get(altar);
        if (beam != null && beam.stream().allMatch(BlockDisplay::isValid)) return;
        removeBeam(altar);
        beams.put(altar, List.of(
                pillar(altar, Material.YELLOW_CONCRETE, 0.4f),
                pillar(altar, Material.YELLOW_STAINED_GLASS, 1.0f)));
    }

    private BlockDisplay pillar(Location altar, Material material, float width) {
        return altar.getWorld().spawn(altar, BlockDisplay.class, d -> {
            d.setBlock(material.createBlockData());
            d.setTransformation(new Transformation(
                    new Vector3f(-width / 2, 0, -width / 2), new Quaternionf(),
                    new Vector3f(width, 200, width), new Quaternionf()));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setViewRange(8f);
            d.setPersistent(false); // never saved, so no leftover beams
        });
    }

    private void removeBeam(Location altar) {
        List<BlockDisplay> beam = beams.remove(altar);
        if (beam != null) beam.forEach(BlockDisplay::remove);
    }

    // ---------- admin commands ----------

    void command(Player p, String action) {
        if (action.equalsIgnoreCase("add")) {
            altars.add(p.getLocation().getBlock().getLocation().add(0.5, 0, 0.5));
            save();
            p.sendMessage(text("Altar added here.", NamedTextColor.GREEN));
        } else if (action.equalsIgnoreCase("remove")) {
            Location altar = near(p.getLocation());
            if (altar != null) {
                altars.remove(altar);
                removeBeam(altar);
            }
            save();
            p.sendMessage(text(altar != null ? "Altar removed." : "No altar within 5 blocks.",
                    NamedTextColor.GREEN));
        } else {
            p.sendMessage(text(altars.size() + " altars:", NamedTextColor.GREEN));
            altars.forEach(a -> p.sendMessage(text(where(a), NamedTextColor.GRAY)));
        }
    }

    // ---------- rituals ----------

    boolean start(Player p, SoulCards.Card card, int target) {
        if (near(p.getLocation()) == null) {
            p.sendMessage(text("Use this within 5 blocks of an altar.", NamedTextColor.RED));
            return false;
        }
        if (rituals.containsKey(p.getUniqueId())) {
            p.sendMessage(text("You already have a ritual running.", NamedTextColor.RED));
            return false;
        }
        Ritual ritual = new Ritual();
        ritual.card = card;
        ritual.target = target;
        ritual.total = plugin.getConfig().getInt("ritual-minutes." + target) * 60;
        ritual.left = ritual.total;
        rituals.put(p.getUniqueId(), ritual);
        Vfx.ritual(plugin, p, card, near(p.getLocation()),
                () -> rituals.get(p.getUniqueId()) == ritual);
        plugin.getServer().broadcast(text(p.getName() + " began upgrading " + card + " to level " + target
                + " at " + where(p.getLocation()) + "!", NamedTextColor.GOLD));
        plugin.getServer().getOnlinePlayers()
                .forEach(o -> o.playSound(o, Sound.BLOCK_END_PORTAL_SPAWN, 0.5f, 1f));
        return true;
    }

    private void tick() {
        for (Location altar : altars) {
            if (altar.getWorld() != null && altar.isChunkLoaded()) {
                showBeam(altar);
                altar.getWorld().spawnParticle(Particle.END_ROD, altar.clone().add(0, 1.5, 0),
                        20, 0.3, 1, 0.3, 0.01);
            }
        }
        for (UUID id : new ArrayList<>(rituals.keySet())) {
            Player p = plugin.getServer().getPlayer(id);
            if (p == null || p.isDead()) continue;
            Ritual ritual = rituals.get(id);
            if (--ritual.left <= 0) {
                plugin.setLevel(p, ritual.card, ritual.target);
                Vfx.upgraded(plugin, p, ritual.card, plugin.icon(ritual.card));
                end(id, p.getName() + " survived! " + ritual.card + " is now level " + ritual.target + ".");
                p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                continue;
            }
            ritual.bar.name(text(p.getName() + " | " + where(p.getLocation()) + " | "
                    + ritual.left / 60 + ":" + String.format("%02d", ritual.left % 60), NamedTextColor.GOLD));
            ritual.bar.progress((float) ritual.left / ritual.total);
            plugin.getServer().getOnlinePlayers().forEach(o -> o.showBossBar(ritual.bar));
        }
    }

    private void end(UUID id, String announcement) {
        Ritual ritual = rituals.remove(id);
        if (ritual == null) return;
        plugin.getServer().getOnlinePlayers().forEach(o -> o.hideBossBar(ritual.bar));
        plugin.getServer().broadcast(text(announcement, NamedTextColor.GOLD));
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        end(e.getPlayer().getUniqueId(), e.getPlayer().getName() + " died. The ritual failed.");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        end(e.getPlayer().getUniqueId(), e.getPlayer().getName() + " left. The ritual failed.");
    }

    // A server stop or reload gives the upgrader back
    void refundAll() {
        new ArrayList<>(beams.keySet()).forEach(this::removeBeam);
        for (UUID id : new ArrayList<>(rituals.keySet())) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) {
                p.getInventory().addItem(plugin.upgrader()).values()
                        .forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
            }
            end(id, "Ritual cancelled by the server. The upgrader was returned.");
        }
    }
}
