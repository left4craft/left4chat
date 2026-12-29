package me.sisko.left4chat.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AmpersandColorsTest {

    @Test
    void literalTextSurvivesFormatting() {
        for (String text : new String[] {"", "&", "&&", "a & b", "&4&lred", "&#FF0000hex", "&!rainbowx", "x&"}) {
            assertEquals(text, AmpersandColors.strip(AmpersandColors.literal(text)));
        }
    }

    @Test
    void literalTextIsOneLineWithoutSectionSigns() {
        assertEquals("hi 4[Owner] x", AmpersandColors.strip(AmpersandColors.literal("hi\r\n§4[Owner] x")));
    }
}
