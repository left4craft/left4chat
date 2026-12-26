package me.sisko.left4chat.command;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.Commands;
import me.sisko.left4chat.Left4Chat;
import me.sisko.left4chat.text.AmpersandColors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * The commands in {@code commands.yml}, which explains what they can do. These
 * used to be MyCommand's.
 */
public final class CustomCommands implements Listener {

    /** Marks an inventory as ours and remembers what each slot runs. */
    private record Menu(Map<Integer, String> commands) implements InventoryHolder {
        @Override
        public Inventory getInventory() {
            throw new UnsupportedOperationException();
        }
    }

    private final Left4Chat plugin;

    public CustomCommands(Left4Chat plugin) {
        this.plugin = plugin;
    }

    /**
     * Registers the commands meant for this server.
     *
     * @param commands Paper's registrar
     */
    public void register(Commands commands) {
        YamlConfiguration file = YamlConfiguration.loadConfiguration(
                new InputStreamReader(plugin.getResource("commands.yml"), StandardCharsets.UTF_8));

        for (String name : file.getKeys(false)) {
            ConfigurationSection command = file.getConfigurationSection(name);
            List<String> servers = command.getStringList("servers");
            if (servers.isEmpty() || servers.contains(plugin.config().serverName())) {
                BasicCommand run = (source, args) -> execute(source.getSender(), command, args);
                commands.register(name, null, command.getStringList("aliases"), run);
            }
        }
    }

    private void execute(CommandSender sender, ConfigurationSection command, String[] args) {
        String permission = command.getString("permission");
        if (permission != null && !sender.hasPermission(permission)) {
            sender.sendMessage(AmpersandColors.format("&cNo permission."));
            return;
        }

        if (command.isList("text")) {
            command.getList("text").forEach(line -> sender.sendMessage(line(line, sender.getName())));
            return;
        }
        if (!(sender instanceof Player player)) {
            PluginCommand.error(sender, "Only a player can use that command.");
            return;
        }

        // The player "types" the result, so nothing added after the command can
        // do more than typing it themselves.
        String typed = args.length == 0 ? "" : " " + String.join(" ", args);

        if (command.isString("run")) {
            player.chat("/" + command.getString("run") + typed);
        } else if (command.isString("say")) {
            player.chat(command.getString("say") + typed);
        } else {
            openMenu(player, command);
        }
    }

    /** A line is either plain text, or text with something to click. */
    private static Component line(Object line, String player) {
        if (!(line instanceof Map<?, ?> clickable)) {
            return AmpersandColors.format(line.toString().replace("{player}", player));
        }

        Component text = AmpersandColors.format(clickable.get("text").toString().replace("{player}", player));
        if (clickable.get("hover") instanceof String hover) {
            text = text.hoverEvent(AmpersandColors.format(hover));
        }
        return text.clickEvent(clickable.get("open") instanceof String url
                ? ClickEvent.openUrl(url)
                : ClickEvent.runCommand("/" + clickable.get("run")));
    }

    private void openMenu(Player player, ConfigurationSection command) {
        Map<Integer, String> commands = new HashMap<>();
        Inventory menu = plugin.getServer().createInventory(
                new Menu(commands), 9, AmpersandColors.format(command.getString("menu")));

        for (Map<?, ?> item : command.getMapList("items")) {
            int slot = (int) item.get("slot");
            ItemStack icon = ItemStack.of(Material.valueOf(item.get("material").toString()));
            icon.editMeta(meta -> {
                meta.displayName(itemText(item.get("name")));
                meta.lore(((List<?>) item.get("lore")).stream().map(CustomCommands::itemText).toList());
            });
            menu.setItem(slot, icon);
            commands.put(slot, item.get("run").toString());
        }

        player.openInventory(menu);
    }

    /** Minecraft shows item text in italics unless told not to. */
    private static Component itemText(Object text) {
        return AmpersandColors.format(text.toString()).decoration(TextDecoration.ITALIC, false);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Menu(Map<Integer, String> commands))) {
            return;
        }

        event.setCancelled(true);

        String command = commands.get(event.getRawSlot());
        if (command != null && event.getWhoClicked() instanceof Player player) {
            player.closeInventory();
            player.chat("/" + command);
        }
    }
}
