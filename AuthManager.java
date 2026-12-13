package com.nexauth;

import at.favre.lib.crypto.bcrypt.BCrypt;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

public final class AuthManager {

    private enum LoginResult { OK, WRONG, NOT_REGISTERED }

    private final NexAuth plugin;
    private final Set<UUID> authenticated = ConcurrentHashMap.newKeySet();
    private final Set<UUID> busy = ConcurrentHashMap.newKeySet();
    private final Set<UUID> blindApplied = ConcurrentHashMap.newKeySet();
    private final Set<String> onlineNames = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Integer> attempts = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> timeouts = new ConcurrentHashMap<>();
    private final Map<UUID, PotionEffect> savedBlindness = new ConcurrentHashMap<>();
    private final ExecutorService worker = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "NexAuth-Hash");
        t.setDaemon(true);
        return t;
    });

    public AuthManager(NexAuth plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ state

    public boolean isAuthenticated(Player player) {
        return authenticated.contains(player.getUniqueId()) || player.hasMetadata("NPC");
    }

    public boolean isLocked(Player player) {
        return !isAuthenticated(player);
    }

    public boolean isNameOnline(String lowerName) {
        return onlineNames.contains(lowerName);
    }

    public void markOnline(Player player) {
        onlineNames.add(player.getName().toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------ join / quit

    public void handleJoin(Player player) {
        UUID id = player.getUniqueId();

        if (plugin.getConfig().getBoolean("bedrock.auto-authenticate", true)
                && plugin.floodgate().isBedrock(id)) {
            authenticated.add(id);
            plugin.debug(player.getName() + " authenticated automatically through Floodgate.");
            return;
        }

        authenticated.remove(id);
        attempts.remove(id);
        applyLock(player);
        startTimeout(player);

        plugin.database().findByUuid(id).whenComplete((account, error) -> sync(() -> {
            if (!player.isOnline() || isAuthenticated(player)) return;
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Database error while checking " + player.getName(), error);
                player.kick(plugin.messages().get("database-error"));
                return;
            }
            sendPrompt(player, account.isPresent());
        }));
    }

    public void handleQuit(Player player) {
        UUID id = player.getUniqueId();
        cancelTimeout(id);
        removeLock(player);
        authenticated.remove(id);
        attempts.remove(id);
        busy.remove(id);
        onlineNames.remove(player.getName().toLowerCase(Locale.ROOT));
    }

    public void shutdown() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeLock(player);
        }
        for (BukkitTask task : timeouts.values()) task.cancel();
        timeouts.clear();
        worker.shutdown();
    }

    // ---------------------------------------------------------- authentication

    public void authenticate(Player player) {
        UUID id = player.getUniqueId();
        authenticated.add(id);
        attempts.remove(id);
        cancelTimeout(id);
        removeLock(player);
        player.clearTitle();
    }

    public void logout(Player player) {
        UUID id = player.getUniqueId();
        authenticated.remove(id);
        attempts.remove(id);
        applyLock(player);
        startTimeout(player);
        plugin.messages().send(player, "logout-success");
        sendPrompt(player, true);
    }

    public boolean validatePassword(Player player, String password) {
        int min = Math.max(1, plugin.getConfig().getInt("authentication.min-password-length", 6));
        int max = Math.min(72, plugin.getConfig().getInt("authentication.max-password-length", 64));
        if (password.length() < min) {
            plugin.messages().send(player, "password-too-short", "min", String.valueOf(min));
            return false;
        }
        if (password.length() > max || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            plugin.messages().send(player, "password-too-long", "max", String.valueOf(max));
            return false;
        }
        return true;
    }

    public void register(Player player, String password) {
        UUID id = player.getUniqueId();
        if (!busy.add(id)) return;
        doRegister(player, password).whenComplete((created, error) -> sync(() -> {
            busy.remove(id);
            if (!player.isOnline()) return;
            if (error != null) {
                databaseError(player, error);
                return;
            }
            if (!created) {
                plugin.messages().send(player, "already-registered");
                return;
            }
            authenticate(player);
            plugin.messages().send(player, "register-success");
        }));
    }

    private CompletableFuture<Boolean> doRegister(Player player, String password) {
        UUID id = player.getUniqueId();
        String name = player.getName();
        return plugin.database().findByUuid(id).thenCompose(existing -> {
            if (existing.isPresent()) {
                return CompletableFuture.completedFuture(Boolean.FALSE);
            }
            return CompletableFuture.supplyAsync(() -> hash(password), worker)
                    .thenCompose(hash -> plugin.database().insert(id, name, hash));
        });
    }

    public void login(Player player, String password) {
        UUID id = player.getUniqueId();
        if (!busy.add(id)) return;
        checkPassword(id, password).whenComplete((result, error) -> sync(() -> {
            busy.remove(id);
            if (!player.isOnline() || isAuthenticated(player)) return;
            if (error != null) {
                databaseError(player, error);
                return;
            }
            switch (result) {
                case OK -> {
                    authenticate(player);
                    plugin.database().touchLogin(id, player.getName()).exceptionally(ex -> {
                        plugin.getLogger().log(Level.WARNING, "Could not update last login", ex);
                        return null;
                    });
                    plugin.messages().send(player, "login-success");
                }
                case NOT_REGISTERED -> {
                    plugin.messages().send(player, "not-registered");
                    sendPrompt(player, false);
                }
                case WRONG -> {
                    int max = plugin.getConfig().getInt("authentication.max-login-attempts", 5);
                    int used = attempts.merge(id, 1, Integer::sum);
                    if (max > 0 && used >= max) {
                        player.kick(plugin.messages().get("too-many-attempts-kick"));
                    } else {
                        String left = max > 0 ? String.valueOf(max - used) : "unlimited";
                        plugin.messages().send(player, "wrong-password", "left", left);
                    }
                }
            }
        }));
    }

    private CompletableFuture<LoginResult> checkPassword(UUID id, String password) {
        return plugin.database().findByUuid(id).thenCompose(account -> {
            if (account.isEmpty()) {
                return CompletableFuture.completedFuture(LoginResult.NOT_REGISTERED);
            }
            String stored = account.get().hash();
            return CompletableFuture.supplyAsync(
                    () -> verify(password, stored) ? LoginResult.OK : LoginResult.WRONG, worker);
        });
    }

    private void databaseError(Player player, Throwable error) {
        plugin.getLogger().log(Level.SEVERE, "Database error for " + player.getName(), error);
        plugin.messages().send(player, "database-error");
    }

    // --------------------------------------------------------------- hashing

    private String hash(String password) {
        int cost = Math.max(4, Math.min(31, plugin.getConfig().getInt("authentication.bcrypt-cost", 12)));
        return BCrypt.withDefaults().hashToString(cost, password.toCharArray());
    }

    private boolean verify(String password, String hash) {
        try {
            return BCrypt.verifyer().verify(password.toCharArray(), hash).verified;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    // ------------------------------------------------------- lock mechanics

    private void applyLock(Player player) {
        UUID id = player.getUniqueId();
        if (!plugin.getConfig().getBoolean("blindness.enabled", true)) return;
        if (!blindApplied.add(id)) return;
        PotionEffect previous = player.getPotionEffect(PotionEffectType.BLINDNESS);
        // An infinite blindness is ours (possibly left over from a crash); anything else is restored later.
        if (previous != null && previous.getDuration() != PotionEffect.INFINITE_DURATION) {
            savedBlindness.put(id, previous);
        }
        int amplifier = Math.max(0, plugin.getConfig().getInt("blindness.amplifier", 0));
        player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS,
                PotionEffect.INFINITE_DURATION, amplifier, false, false, false));
    }

    private void removeLock(Player player) {
        UUID id = player.getUniqueId();
        if (!blindApplied.remove(id)) return;
        player.removePotionEffect(PotionEffectType.BLINDNESS);
        PotionEffect previous = savedBlindness.remove(id);
        if (previous != null) player.addPotionEffect(previous);
    }

    private void sendPrompt(Player player, boolean registered) {
        String prefix = registered ? "login" : "register";
        int timeout = plugin.getConfig().getInt("authentication.timeout-seconds", 60);
        int stay = timeout > 0 ? timeout : 3600;
        player.showTitle(Title.title(
                plugin.messages().get(prefix + "-title"),
                plugin.messages().get(prefix + "-subtitle"),
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(stay), Duration.ofMillis(500))));
        player.sendMessage(plugin.messages().get(prefix + "-instruction"));
    }

    private void startTimeout(Player player) {
        UUID id = player.getUniqueId();
        cancelTimeout(id);
        int seconds = plugin.getConfig().getInt("authentication.timeout-seconds", 60);
        if (seconds <= 0) return;
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            timeouts.remove(id);
            if (player.isOnline() && !isAuthenticated(player)) {
                player.kick(plugin.messages().get("timeout-kick"));
            }
        }, seconds * 20L);
        timeouts.put(id, task);
    }

    private void cancelTimeout(UUID id) {
        BukkitTask task = timeouts.remove(id);
        if (task != null) task.cancel();
    }

    private void sync(Runnable action) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, action);
        }
    }
}
