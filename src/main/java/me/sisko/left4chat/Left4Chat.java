package me.sisko.left4chat;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import com.google.gson.JsonObject;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import me.sisko.left4chat.chat.ChatListener;
import me.sisko.left4chat.chat.ChatSubscriber;
import me.sisko.left4chat.command.CustomCommands;
import me.sisko.left4chat.command.DiscordCommand;
import me.sisko.left4chat.command.ListCommand;
import me.sisko.left4chat.command.LockdownCommand;
import me.sisko.left4chat.command.MessageCommand;
import me.sisko.left4chat.command.ReplyCommand;
import me.sisko.left4chat.command.SimpleCommands;
import me.sisko.left4chat.console.ConsoleRelay;
import me.sisko.left4chat.integration.Nicknames;
import me.sisko.left4chat.integration.Permissions;
import me.sisko.left4chat.presence.AfkService;
import me.sisko.left4chat.presence.PlayerDirectory;
import me.sisko.left4chat.redis.RedisBridge;
import me.sisko.left4chat.sql.DiscordLinkRepository;
import me.sisko.left4chat.sql.VoteRepository;
import me.sisko.left4chat.text.AmpersandColors;
import me.sisko.left4chat.ui.Captcha;
import me.sisko.left4chat.ui.ServerSelector;
import me.sisko.left4chat.vote.DeathBack;
import me.sisko.left4chat.vote.DeathDrops;
import me.sisko.left4chat.vote.LockedCommands;
import me.sisko.left4chat.vote.Votes;
import net.luckperms.api.LuckPerms;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Cross-server chat, private messages, AFK tracking and Discord account linking.
 *
 * <p>The Paper 26.2 rewrite of the plugin that used to live in
 * {@code me.sisko.left4chat.util.Main} -- a 555-line class that was the plugin,
 * the listener, the Redis client, the AFK service and the chat renderer all at
 * once, reachable from anywhere through a public static field.
 *
 * <p>The wire format is untouched. Every Redis key, channel and JSON field is
 * exactly what it was, because the Velocity plugin and the Discord bot read the
 * same ones.
 */
public final class Left4Chat extends JavaPlugin {

    private Left4ChatConfig config;
    private RedisBridge redis;
    private DiscordLinkRepository discordLinks;
    private Votes votes;
    private Permissions permissions;
    private Nicknames nicknames;
    private PlayerDirectory playerDirectory;
    private AfkService afk;
    private ServerSelector selector;
    private Captcha captcha;

    /** The rank last sent to Discord, for everyone on this server. */
    private final Map<UUID, String> discordRoles = new ConcurrentHashMap<>();

    /** Whether chat is locked. Refreshed from Redis, so that chat never waits for it. */
    private volatile boolean chatLocked;

    private BukkitTask pollTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        RegisteredServiceProvider<LuckPerms> luckPerms =
                getServer().getServicesManager().getRegistration(LuckPerms.class);
        if (luckPerms == null) {
            getLogger().severe("LuckPerms is not loaded; Left4Chat cannot start.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        permissions = new Permissions(luckPerms.getProvider());
        nicknames = Nicknames.of(getServer());
        if (!nicknames.available()) {
            getLogger().warning("Nicky is not running; players will be shown by username.");
        }

        // Built before start(), because start() opens the console relay and a
        // relayed "stop" arriving straight away calls evacuate(), which needs
        // the selector to move players.
        selector = new ServerSelector(this);
        captcha = new Captcha(this);

        try {
            start();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Left4Chat could not start", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");
        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(selector, this);
        getServer().getPluginManager().registerEvents(captcha, this);

        PluginManager plugins = getServer().getPluginManager();
        plugins.registerEvents(new LockedCommands(() -> votes.streaksOn(), survivalWithEssentials(),
                plugins.isPluginEnabled("PlotSquared")), this);
        if (survivalWithEssentials()) {
            plugins.registerEvents(new DeathBack(() -> votes.streaksOn()), this);
            plugins.registerEvents(new DeathDrops(), this);
        } else if (config.serverName().equals("survival")) {
            getLogger().warning("EssentialsX is not running, so nobody is paid for votes.");
        }

        registerCommands();
        permissions.onUpdate(this, this::onPermissionUpdate);
    }

    @Override
    public void onDisable() {
        if (pollTask != null) {
            pollTask.cancel();
        }
        if (redis != null) {
            redis.close();
        }
        if (votes != null) {
            votes.close();
        }
        if (discordLinks != null) {
            discordLinks.close();
        }
    }

    /**
     * Re-reads config.yml and rebuilds the Redis and Postgres connections.
     *
     * @throws Exception if the new settings are unusable
     */
    public void reloadLeft4Chat() throws Exception {
        reloadConfig();

        if (pollTask != null) {
            pollTask.cancel();
        }
        RedisBridge oldRedis = redis;
        DiscordLinkRepository oldLinks = discordLinks;
        Votes oldVotes = votes;

        start();

        if (oldRedis != null) {
            oldRedis.close();
        }
        if (oldVotes != null) {
            oldVotes.close();
        }
        if (oldLinks != null) {
            oldLinks.close();
        }
    }

    private void start() throws Exception {
        config = Left4ChatConfig.from(getConfig(), YamlConfiguration.loadConfiguration(
                new InputStreamReader(getResource("messages.yml"), StandardCharsets.UTF_8)));

        redis = new RedisBridge(getLogger(), config.redis());
        discordLinks = new DiscordLinkRepository(getLogger(), config.database());
        checkDatabase(discordLinks);
        votes = new Votes(this, new VoteRepository(discordLinks.dataSource()), survivalWithEssentials());

        playerDirectory = new PlayerDirectory(getLogger(), redis, config.keys());
        afk = new AfkService(this, redis, config.keys(), config.afk(), permissions);

        redis.subscribe(config.keys().chatChannel(), new ChatSubscriber(this)::accept);

        // Taken over from the Left4Craft plugin, which existed to do only this.
        if (config.consoleRelay()) {
            String channel = ConsoleRelay.channel(config);
            redis.subscribe(channel, new ConsoleRelay(this)::accept);
            getLogger().info("Console relay listening on " + channel);
        }

        redis.subscribe("minecraft.votes", uuid -> votes.pay(UUID.fromString(uuid)));

        redis.startSubscriber();

        // One async poll refreshes the chat lock, the roster and the AFK set, all
        // of which are written by other servers. Five seconds is far cheaper than the old
        // behaviour of re-reading them on every command and every keystroke.
        pollTask = getServer().getScheduler().runTaskTimerAsynchronously(this, () -> {
            refreshChatLock();
            playerDirectory.refresh();
            afk.refresh();
        }, 20L, 100L);

        if (config.afk().autoAwaySeconds() > 0) {
            getServer().getScheduler().runTaskTimer(this, () -> afk.sweepIdlePlayers(), 200L, 200L);
        }

        getLogger().info("Redis " + config.redis().host() + ":" + config.redis().port()
                + ", Postgres " + config.database().host() + ":" + config.database().port()
                + "/" + config.database().database());
    }

    /** The server that pays for votes, and where most of what a streak unlocks works. */
    private boolean survivalWithEssentials() {
        return config.serverName().equals("survival")
                && getServer().getPluginManager().isPluginEnabled("Essentials");
    }

    /** Only account linking needs the database, so start without waiting for it. */
    private void checkDatabase(DiscordLinkRepository links) {
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            try {
                links.createTable();
            } catch (SQLException e) {
                getLogger().warning("Postgres is unreachable, so account linking is down until it"
                        + " is back: " + e.getMessage());
            }
        });
    }

    private void registerCommands() {
        MessageCommand message = new MessageCommand(this);
        ReplyCommand reply = new ReplyCommand(this, message);
        CustomCommands custom = new CustomCommands(this);
        getServer().getPluginManager().registerEvents(custom, this);

        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            var commands = event.registrar();
            commands.register("discord", "Sync with the Left4Craft Discord", List.of(),
                    new DiscordCommand(this));
            commands.register("announce", "Send a message to the entire network", List.of(),
                    new SimpleCommands.Announce(this));
            commands.register("game", "Open the server selector", List.of(),
                    new SimpleCommands.Game(this));
            // Registered one by one because Paper skips an alias that another
            // plugin already has, and EssentialsX has most of these. A command's
            // own name takes over.
            for (String label : List.of("msg", "m", "t", "tell", "pm", "message", "w", "whisper")) {
                commands.register(label, "Message a player on any server", List.of(), message);
            }
            for (String label : List.of("reply", "r")) {
                commands.register(label, "Reply to your last private message", List.of(), reply);
            }
            commands.register("afk", "Toggle AFK status", List.of(),
                    new SimpleCommands.Afk(this));
            commands.register("ggivecosmetic", "Grant cosmetics network-wide", List.of(),
                    new SimpleCommands.GlobalGiveCosmetic(this));
            commands.register("verify", "Verify your account", List.of(),
                    new SimpleCommands.Verify(this));
            commands.register("chatlock", "Lock chat behind /verify", List.of(),
                    new LockdownCommand(this));
            commands.register("chatreload", "Reload Left4Chat", List.of(),
                    new SimpleCommands.Reload(this));
            commands.register("list", "List everyone online across the network", List.of(),
                    new ListCommand(this));
            custom.register(commands);
        });
    }

    /**
     * Sends everyone to the fallback server before this one goes away.
     *
     * <p>Called from three places: a player running {@code /stop}, the console
     * running it, and the console relay receiving it over Redis. The relay needs
     * its own call because {@code Bukkit.dispatchCommand} does not fire
     * {@link org.bukkit.event.server.ServerCommandEvent}.
     */
    public void evacuate() {
        for (Player player : getServer().getOnlinePlayers()) {
            player.sendMessage(AmpersandColors.format(config.messages().restarting()));
            selector.connect(player, config.fallbackServer());
        }
    }

    /**
     * Marks a player as having passed the captcha.
     *
     * <p>The old code did this by building the string
     * {@code "lp user " + name + " permission set left4chat.verified"} and
     * dispatching it through the console, which meant a player whose name the
     * command parser disliked simply never got verified.
     *
     * @param player the player
     */
    public void grantVerified(Player player) {
        permissions.grant(player, config.chat().verifiedPermission())
                .exceptionally(error -> {
                    getLogger().log(Level.WARNING,
                            "Could not mark " + player.getName() + " as verified", error);
                    return null;
                });
    }

    /** Gives a player who is online their new rank on Discord too. */
    private void onPermissionUpdate(UUID uuid) {
        Player player = getServer().getPlayer(uuid);
        // Whether the rank changed is only known once a sync that is running has finished.
        if (player != null && discordRoles.containsKey(uuid)) {
            runDiscordSync(player, false);
        }
    }

    /** Linking an account makes a guest a user. */
    private static String discordRole(String group) {
        return group.equals("guest") || group.equals("default") ? "user" : group;
    }

    void forgetDiscordRole(Player player) {
        discordRoles.remove(player.getUniqueId());
    }

    /**
     * Pushes a player's nickname and rank to the Discord bot, and promotes them
     * out of the guest group once they have linked an account.
     *
     * @param player the player
     */
    public void syncDiscordProfile(Player player) {
        // Not a role yet, but from now on changes count.
        discordRoles.putIfAbsent(player.getUniqueId(), "");
        runDiscordSync(player, true);
    }

    /** One at a time, each with the rank of that moment, so the last one sent is the right one. */
    private void runDiscordSync(Player player, boolean always) {
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            synchronized (discordRoles) {
                sendDiscordProfile(player, always);
            }
        });
    }

    private void sendDiscordProfile(Player player, boolean always) {
        String username = player.getName();
        UUID uuid = player.getUniqueId();
        String group = permissions.primaryGroup(player);
        String role = discordRole(group);
        boolean unranked = !group.equals(role);

        if (!always && role.equals(discordRoles.get(uuid))) {
            return;
        }

        OptionalLong discordId;
        try {
            discordId = discordLinks.findDiscordId(uuid);
        } catch (SQLException e) {
            getLogger().log(Level.WARNING, "Could not look up the Discord link for " + username, e);
            return;
        }
        if (discordId.isEmpty()) {
            getLogger().fine("No Discord account linked for " + username);
            discordRoles.replace(uuid, role); // linking one sends it
            return;
        }

        // Their next server does this, and Nicky would keep what we load here.
        if (!player.isOnline()) {
            return;
        }

        String id = String.valueOf(discordId.getAsLong());

        nicknames.load(uuid, username).ifPresent(nickname -> {
            JsonObject setUser = new JsonObject();
            setUser.addProperty("command", "setuser");
            setUser.addProperty("id", id);
            setUser.addProperty("nick", nickname);
            redis.publish(config.keys().botCommandChannel(), setUser.toString());

            // Keep the stored nickname current, so the bot's own queries agree.
            discordLinks.saveNickname(uuid, nickname);
        });

        JsonObject setGroup = new JsonObject();
        setGroup.addProperty("command", "setgroup");
        setGroup.addProperty("id", id);
        setGroup.addProperty("group", role);

        // Otherwise the next change to their permissions tries again.
        if (redis.publish(config.keys().botCommandChannel(), setGroup.toString())) {
            discordRoles.replace(uuid, role);
        }

        getLogger().info("Linked Minecraft account " + username + " to Discord account " + id);

        if (unranked) {
            permissions.addToGroup(player, "user")
                    .thenAccept(changed -> getLogger().info("Promoted " + username + " to user."));
        }
    }

    /**
     * The current settings.
     *
     * @return the config snapshot
     */
    public Left4ChatConfig config() {
        return config;
    }

    /**
     * The Redis connection.
     *
     * @return the bridge
     */
    public RedisBridge redis() {
        return redis;
    }

    /**
     * The Discord account links.
     *
     * @return the repository
     */
    public DiscordLinkRepository discordLinks() {
        return discordLinks;
    }

    /**
     * Votes and what they pay.
     *
     * @return the votes
     */
    public Votes votes() {
        return votes;
    }

    /**
     * Permission, group and prefix lookups.
     *
     * @return the wrapper
     */
    public Permissions permissions() {
        return permissions;
    }

    /**
     * Nickname lookups.
     *
     * @return the wrapper
     */
    public Nicknames nicknames() {
        return nicknames;
    }

    /**
     * Whether chat is locked to verified players. Never blocks -- answers from
     * the last poll.
     *
     * @return whether chat is locked
     */
    public boolean chatLocked() {
        return chatLocked;
    }

    /** Synchronized with {@link #storeChatLock}, so that it can't bring back an older value. */
    private synchronized void refreshChatLock() {
        String stored = redis.get(config.keys().lockdownKey());
        // Null also means that Redis is down, which must not unlock chat.
        if (stored != null) {
            chatLocked = stored.equals("true");
        }
    }

    /**
     * Changes the lock on every server, and here without waiting for the next
     * poll. Blocks; call from an async thread.
     *
     * @param locked whether to lock chat
     * @return whether Redis took it. If not, nothing changed
     */
    public synchronized boolean storeChatLock(boolean locked) {
        if (!redis.set(config.keys().lockdownKey(), String.valueOf(locked))) {
            return false;
        }
        chatLocked = locked;
        return true;
    }

    /**
     * The network roster.
     *
     * @return the directory
     */
    public PlayerDirectory playerDirectory() {
        return playerDirectory;
    }

    /**
     * AFK state.
     *
     * @return the service
     */
    public AfkService afk() {
        return afk;
    }

    /**
     * The {@code /game} menu.
     *
     * @return the selector
     */
    public ServerSelector selector() {
        return selector;
    }

    /**
     * The {@code /verify} captcha.
     *
     * @return the captcha
     */
    public Captcha captcha() {
        return captcha;
    }
}
