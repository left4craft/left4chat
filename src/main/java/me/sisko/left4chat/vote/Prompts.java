package me.sisko.left4chat.vote;

import me.sisko.left4chat.text.AmpersandColors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;

/** Lines that end in something to click. The colors are those of the proxy's streak messages. */
final class Prompts {

    private static final Component VOTE = button("[Vote]", "https://l4c.link/vote");
    private static final Component PATRON = button("[Patron]", "https://l4c.link/shop");

    private Prompts() {
    }

    static Component vote(String text) {
        return Component.textOfChildren(text(text), VOTE);
    }

    /** For what either of them unlocks. */
    static Component voteOrPatron(String text) {
        return Component.textOfChildren(text(text), VOTE, Component.space(), PATRON);
    }

    private static Component text(String text) {
        return AmpersandColors.format("&6" + text + " ");
    }

    private static Component button(String label, String url) {
        return AmpersandColors.format("&c" + label).clickEvent(ClickEvent.openUrl(url));
    }
}
