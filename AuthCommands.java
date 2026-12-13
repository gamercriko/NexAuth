package com.nexauth;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class AuthCommands implements CommandExecutor, TabCompleter {

    private final NexAuth plugin;

    public AuthCommands(NexAuth plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "register" -> register(sender, args);
            case "login" -> login(sender, args);
            case "logout" -> logout(sender);
            case "settittle" -> setTitle(sender, args);
            case "authreload" -> reload(sender);
            default -> { return false; }
        }
        return true;
    }

    private void register(CommandSender sender, String[] args) {
        Messages m = plugin.messages();
        if (!(sender instanceof Player player)) {
            m.send(sender, "player-only");
            return;
        }
        if (plugin.auth().isAuthenticated(player)) {
            m.send(player, "already-logged-in");
            return;
        }
        if (args.length != 2) {
            m.send(player, "usage-register");
            return;
        }
        if (!args[0].equals(args[1])) {
            m.send(player, "password-mismatch");
            return;
        }
        if (!plugin.auth().validatePassword(player, args[0])) return;
        plugin.auth().register(player, args[0]);
    }

    private void login(CommandSender sender, String[] args) {
        Messages m = plugin.messages();
        if (!(sender instanceof Player player)) {
            m.send(sender, "player-only");
            return;
        }
        if (plugin.auth().isAuthenticated(player)) {
            m.send(player, "already-logged-in");
            return;
        }
        if (args.length != 1) {
            m.send(player, "usage-login");
            return;
        }
        plugin.auth().login(player, args[0]);
    }

    private void logout(CommandSender sender) {
        Messages m = plugin.messages();
        if (!(sender instanceof Player player)) {
            m.send(sender, "player-only");
            return;
        }
        if (!plugin.auth().isAuthenticated(player)) {
            m.send(player, "not-logged-in");
            return;
        }
        if (plugin.floodgate().isBedrock(player.getUniqueId())) {
            m.send(player, "bedrock-no-logout");
            return;
        }
        plugin.auth().logout(player);
    }

    private void setTitle(CommandSender sender, String[] args) {
        Messages m = plugin.messages();
        if (!sender.hasPermission("nexauth.settitle") && !sender.hasPermission("nexauth.admin")) {
            m.send(sender, "no-permission");
            return;
        }
        if (args.length == 0) {
            m.send(sender, "usage-settitle");
            return;
        }
        plugin.getConfig().set("title", String.join(" ", args));
        plugin.saveConfig();
        m.send(sender, "title-updated");
    }

    private void reload(CommandSender sender) {
        Messages m = plugin.messages();
        if (!sender.hasPermission("nexauth.reload") && !sender.hasPermission("nexauth.admin")) {
            m.send(sender, "no-permission");
            return;
        }
        plugin.reloadConfig();
        m.send(sender, "config-reloaded");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }
}
