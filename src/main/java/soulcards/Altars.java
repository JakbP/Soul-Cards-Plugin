package soulcards;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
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
        SoulCards.Card card; // null for a slot expansion
        int target;
        int total;
        int left;
        BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
    }

    private final SoulCards plugin;
    private final File file;
    private final YamlConfiguration saved;
    private final List<Location> altars = new ArrayList<>();
    private final List<Location> expanding = new ArrayList<>();
    private final Map<UUID, Ritual> rituals = new HashMap<>();
    private final Map<Location, List<BlockDisplay>> beams = new HashMap<>();

    Altars(SoulCards plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "altars.yml");
        saved = YamlConfiguration.loadConfiguration(file);
        for (Object entry : saved.getList("altars", List.of())) {
            if (entry instanceof Location at) altars.add(at);
        }
        for (Object entry : saved.getList("expanding", List.of())) {
            if (entry instanceof Location at) expanding.add(at);
        }
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    private void save() {
        saved.set("altars", altars);
        saved.set("expanding", expanding);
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

    private Location near(Location from, List<Location> spots) {
        for (Location altar : spots) {
            if (altar.getWorld() != null && altar.getWorld().equals(from.getWorld())
                    && altar.distanceSquared(from) <= 25) return altar;
        }
        return null;
    }

    // ---------- beams ----------

    // A solid core inside a see-through shell
    private void showBeam(Location altar, Material core, Material shell) {
        List<BlockDisplay> beam = beams.get(altar);
        if (beam != null && beam.stream().allMatch(BlockDisplay::isValid)) return;
        removeBeam(altar);
        beams.put(altar, List.of(
                pillar(altar, core, 0.4f),
                pillar(altar, shell, 1.0f)));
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
        Location here = p.getLocation().getBlock().getLocation().add(0.5, 0, 0.5);
        if (action.equalsIgnoreCase("add")) {
            altars.add(here);
            save();
            p.sendMessage(text("Altar added here.", NamedTextColor.GREEN));
        } else if (action.equalsIgnoreCase("expanding")) {
            expanding.add(here);
            save();
            p.sendMessage(text("Expanding altar added here.", NamedTextColor.GREEN));
        } else if (action.equalsIgnoreCase("remove")) {
            Location altar = near(p.getLocation(), altars);
            if (altar == null) altar = near(p.getLocation(), expanding);
            if (altar != null) {
                altars.remove(altar);
                expanding.remove(altar);
                removeBeam(altar);
            }
            save();
            p.sendMessage(text(altar != null ? "Altar removed." : "No altar within 5 blocks.",
                    NamedTextColor.GREEN));
        } else {
            p.sendMessage(text(altars.size() + " upgrade altars:", NamedTextColor.GREEN));
            altars.forEach(a -> p.sendMessage(text(where(a), NamedTextColor.GRAY)));
            p.sendMessage(text(expanding.size() + " expanding altars:", NamedTextColor.RED));
            expanding.forEach(a -> p.sendMessage(text(where(a), NamedTextColor.GRAY)));
        }
    }

    // ---------- rituals ----------

    boolean start(Player p, SoulCards.Card card, int target) {
        Location altar = near(p.getLocation(), altars);
        if (altar == null) {
            p.sendMessage(text("Use this within 5 blocks of an altar.", NamedTextColor.RED));
            return false;
        }
        return begin(p, altar, card, target, plugin.getConfig().getInt("ritual-minutes." + target),
                Vfx.colour(card), "upgrading " + card + " to level " + target);
    }

    boolean startExpansion(Player p, int number) {
        Location altar = near(p.getLocation(), expanding);
        if (altar == null) {
            p.sendMessage(text("Use this within 5 blocks of an expanding altar.", NamedTextColor.RED));
            return false;
        }
        return begin(p, altar, null, number, plugin.getConfig().getInt("expand-minutes." + number),
                Color.RED, "expanding their card slots");
    }

    private boolean begin(Player p, Location altar, SoulCards.Card card, int target, int minutes,
                          Color colour, String doing) {
        if (rituals.containsKey(p.getUniqueId())) {
            p.sendMessage(text("You already have a ritual running.", NamedTextColor.RED));
            return false;
        }
        Ritual ritual = new Ritual();
        ritual.card = card;
        ritual.target = target;
        ritual.total = minutes * 60;
        ritual.left = ritual.total;
        if (card == null) ritual.bar.color(BossBar.Color.RED);
        rituals.put(p.getUniqueId(), ritual);
        Vfx.ritual(plugin, p, colour, altar, () -> rituals.get(p.getUniqueId()) == ritual);
        plugin.getServer().broadcast(text(p.getName() + " began " + doing
                + " at " + where(p.getLocation()) + "!", NamedTextColor.GOLD));
        plugin.getServer().getOnlinePlayers()
                .forEach(o -> o.playSound(o, Sound.BLOCK_END_PORTAL_SPAWN, 0.5f, 1f));
        return true;
    }

    private void tick() {
        for (Location altar : altars) {
            if (altar.getWorld() != null && altar.isChunkLoaded()) {
                showBeam(altar, Material.YELLOW_CONCRETE, Material.YELLOW_STAINED_GLASS);
                altar.getWorld().spawnParticle(Particle.END_ROD, altar.clone().add(0, 1.5, 0),
                        20, 0.3, 1, 0.3, 0.01);
            }
        }
        for (Location altar : expanding) {
            if (altar.getWorld() != null && altar.isChunkLoaded()) {
                showBeam(altar, Material.RED_CONCRETE, Material.RED_STAINED_GLASS);
                altar.getWorld().spawnParticle(Particle.DUST, altar.clone().add(0, 1.5, 0),
                        20, 0.3, 1, 0.3, 0, new Particle.DustOptions(Color.RED, 1.5f));
            }
        }
        for (UUID id : new ArrayList<>(rituals.keySet())) {
            Player p = plugin.getServer().getPlayer(id);
            if (p == null || p.isDead()) continue;
            Ritual ritual = rituals.get(id);
            if (--ritual.left <= 0) {
                SoulCards.Card shown = ritual.card;
                String result;
                if (shown == null) {
                    shown = plugin.addSlot(p);
                    result = " survived and gained a card slot!";
                    p.sendMessage(text("Your new card: " + shown, NamedTextColor.GOLD));
                } else {
                    plugin.setLevel(p, shown, ritual.target);
                    result = " survived! " + shown + " is now level " + ritual.target + ".";
                }
                Vfx.upgraded(plugin, p, Vfx.colour(shown), plugin.icon(shown));
                end(id, p.getName() + result);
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
                p.getInventory().addItem(rituals.get(id).card == null ? plugin.expander() : plugin.upgrader()).values()
                        .forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
            }
            end(id, "Ritual cancelled by the server. Your item was returned.");
        }
    }
}
