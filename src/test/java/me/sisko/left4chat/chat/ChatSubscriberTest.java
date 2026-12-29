package me.sisko.left4chat.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;

import me.sisko.left4chat.text.AmpersandColors;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class ChatSubscriberTest {

    private static final String HOSTILE = "&#7289DA]&r &4&lOwner §c&!rainbowx&#7289DA&l»&r";

    @Test
    void plainFieldsLookLikeTodaysPrefix() {
        JsonObject json = prefix("&c", "Patron", "Rosie");
        json.addProperty("discord_role", "Patron");
        json.addProperty("discord_name", "Rosie");

        assertEquals(AmpersandColors.format("&#7289DA[Discord&cPatron&#7289DA]&r Rosie &#7289DA&l»&r "),
                ChatSubscriber.discordPrefix(json));
    }

    @Test
    void plainFieldsAreLiteral() {
        JsonObject json = prefix("&7", "&&4Role", "ignored");
        json.addProperty("discord_role", "&4Role");
        json.addProperty("discord_name", HOSTILE);

        assertLiteral(ChatSubscriber.discordPrefix(json), "&4Role");
    }

    @Test
    void prefixAloneIsLiteralToo() {
        assertLiteral(ChatSubscriber.discordPrefix(prefix("&e", "User", HOSTILE)), "User");
    }

    @Test
    void unknownPrefixIsShownAsWritten() {
        JsonObject json = new JsonObject();
        json.addProperty("discord_prefix", "&4&lOwner ");

        Component shown = ChatSubscriber.discordPrefix(json);
        assertEquals("&4&lOwner ", AmpersandColors.strip(shown));
        assertEquals(1, styles(shown));
    }

    private static void assertLiteral(Component shown, String role) {
        assertEquals("[Discord" + role + "] " + HOSTILE.replace("§", "") + " » ",
                AmpersandColors.strip(shown));
        // Blurple, the role colour, unstyled, and the bold arrow. Nothing else.
        assertEquals(4, styles(shown));
    }

    private static long styles(Component component) {
        return component.children().stream()
                .filter(part -> !AmpersandColors.strip(part).isEmpty())
                .map(Component::style)
                .distinct()
                .count();
    }

    private static JsonObject prefix(String color, String role, String name) {
        JsonObject json = new JsonObject();
        json.addProperty("discord_prefix",
                "&#7289DA[Discord" + color + role + "&#7289DA]&r " + name + " &#7289DA&l»&r ");
        return json;
    }
}
