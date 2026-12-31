package soulcards;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

import java.io.File;
import java.io.IOException;
import java.util.*;

// Teams: unless the leader turns friendly fire on, teammates cannot be hurt or targeted
class Teams implements Listener, CommandExecutor {

    private final SoulCards plugin;
    private final File file;
    private final Map<UUID, Set<UUID>> teams = new HashMap<>(); // leader -> everyone, leader included
    private final Map<UUID, UUID> invites = new HashMap<>();    // invited -> leader

    private final Set<UUID> friendlyFire = new HashSet<>();     // leaders who turned it on

    Teams(SoulCards plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "teams.yml");
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
        saved.getStringList("friendly-fire").forEach(id -> friendlyFire.add(UUID.fromString(id)));
        for (String leader : saved.getKeys(false)) {
            if (leader.equals("friendly-fire")) continue;
            Set<UUID> members = new LinkedHashSet<>();
            saved.getStringList(leader).forEach(id -> members.add(UUID.fromString(id)));
            teams.put(UUID.fromString(leader), members);
        }
    }

    private void save() {
        YamlConfiguration saved = new YamlConfiguration();
        teams.forEach((leader, members) ->
                saved.set(leader.toString(), members.stream().map(UUID::toString).toList()));
        saved.set("friendly-fire", friendlyFire.stream().map(UUID::toString).toList());
        try {
            saved.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save teams: " + ex.getMessage());
        }
    }

    private UUID leaderOf(UUID id) {
        for (var team : teams.entrySet()) {
            if (team.getValue().contains(id)) return team.getKey();
        }
        return null;
    }

    boolean same(Player player, Entity other) {
        if (!(other instanceof Player) || other.equals(player)) return false;
        UUID leader = leaderOf(player.getUniqueId());
        return leader != null && !friendlyFire.contains(leader)
                && teams.get(leader).contains(other.getUniqueId());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onFriendlyFire(EntityDamageEvent e) {
        if (e.getDamageSource().getCausingEntity() instanceof Player attacker
                && same(attacker, e.getEntity())) {
            e.setCancelled(true);
        }
    }

    private static void say(Player p, String text) {
        p.sendMessage(Component.text(text, NamedTextColor.AQUA));
    }

    private String name(UUID id) {
        String name = plugin.getServer().getOfflinePlayer(id).getName();
        return name == null ? "unknown" : name;
    }

    private void tell(Set<UUID> members, String text) {
        for (UUID id : members) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) say(p, text);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return false;
        UUID id = p.getUniqueId();
        UUID leader = leaderOf(id);
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        int max = plugin.getConfig().getInt("team-max", 4);
        switch (action) {
            case "invite" -> {
                Player target = args.length < 2 ? null : plugin.getServer().getPlayerExact(args[1]);
                if (target == null || target.equals(p)) say(p, "Use /teams invite <online player>");
                else if (leader != null && !leader.equals(id)) say(p, "Only the team leader can invite.");
                else if (leaderOf(target.getUniqueId()) != null) say(p, "They are already in a team.");
                else if (leader != null && teams.get(id).size() >= max) say(p, "Your team is full.");
                else {
                    invites.put(target.getUniqueId(), id);
                    say(p, "Invited " + target.getName() + ".");
                    say(target, p.getName() + " invited you to their team. Type /teams accept");
                }
            }
            case "accept" -> {
                UUID from = invites.remove(id);
                if (from == null || plugin.getServer().getPlayer(from) == null) say(p, "You have no invite.");
                else if (leader != null) say(p, "Leave your team first.");
                else if (leaderOf(from) != null && !from.equals(leaderOf(from))) say(p, "That invite is no longer valid.");
                else {
                    Set<UUID> team = teams.computeIfAbsent(from, k -> new LinkedHashSet<>(List.of(from)));
                    if (team.size() >= max) say(p, "That team is full.");
                    else {
                        team.add(id);
                        save();
                        tell(team, p.getName() + " joined the team.");
                    }
                }
            }
            case "leave" -> {
                if (leader == null) say(p, "You are not in a team.");
                else if (leader.equals(id)) say(p, "You are the leader. Use /teams disband");
                else {
                    tell(teams.get(leader), p.getName() + " left the team.");
                    teams.get(leader).remove(id);
                    save();
                }
            }
            case "kick" -> {
                if (leader == null || !leader.equals(id)) say(p, "Only the team leader can kick.");
                else {
                    UUID gone = args.length < 2 ? null : teams.get(id).stream()
                            .filter(m -> !m.equals(id) && name(m).equalsIgnoreCase(args[1]))
                            .findFirst().orElse(null);
                    if (gone == null) say(p, "Use /teams kick <teammate>");
                    else {
                        tell(teams.get(id), name(gone) + " was kicked from the team.");
                        teams.get(id).remove(gone);
                        save();
                    }
                }
            }
            case "friendlyfire", "ff" -> {
                if (leader == null || !leader.equals(id)) say(p, "Only the team leader can change friendly fire.");
                else {
                    boolean on = !friendlyFire.remove(id);
                    if (on) friendlyFire.add(id);
                    save();
                    tell(teams.get(id), "Friendly fire is now " + (on ? "ON. You can hurt each other." : "OFF."));
                }
            }
            case "disband" -> {
                if (leader == null || !leader.equals(id)) say(p, "Only the team leader can disband.");
                else {
                    friendlyFire.remove(id);
                    tell(teams.remove(id), "The team was disbanded.");
                    invites.values().removeIf(id::equals);
                    save();
                }
            }
            case "list" -> {
                if (leader == null) say(p, "You are not in a team.");
                else say(p, "Team (leader " + name(leader) + "): "
                        + String.join(", ", teams.get(leader).stream().map(this::name).toList())
                        + " | Friendly fire: " + (friendlyFire.contains(leader) ? "ON" : "OFF"));
            }
            default -> say(p, "/teams invite <player> | accept | leave | kick <player> | friendlyfire | disband | list");
        }
        return true;
    }
}
