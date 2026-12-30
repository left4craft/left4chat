package me.sisko.left4chat.vote;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.function.Function;

import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;

/** Stand-ins for a server and its players, which can only do what a test gave them. */
final class Fakes {

    private Fakes() {
    }

    @SuppressWarnings("unchecked")
    static <T> T fake(Class<T> type, Map<String, Function<Object[], Object>> methods) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            Function<Object[], Object> answer = methods.get(method.getName());
            if (answer == null) {
                throw new UnsupportedOperationException(method.toString());
            }
            return answer.apply(args);
        });
    }

    /** A server that knows these labels, each with the name of its command. */
    static Server server(Map<String, String> labels) {
        CommandMap commands = fake(CommandMap.class, Map.of("getCommand", args -> {
            String name = labels.get(((String) args[0]).toLowerCase());
            return name == null ? null : new Command(name) {
                @Override
                public boolean execute(CommandSender sender, String label, String[] typed) {
                    return true;
                }
            };
        }));
        return fake(Server.class, Map.of("getCommandMap", args -> commands));
    }
}
