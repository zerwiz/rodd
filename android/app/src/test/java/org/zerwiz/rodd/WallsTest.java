package org.zerwiz.rodd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class WallsTest {
    private static final List<String> NONE = Collections.emptyList();

    @Test
    public void banksPasswordsAndAuthenticatorsAreLeftAlone() {
        for (String pkg : new String[] { "com.bankid.bus", "se.bankgirot.swish", "x8bitwarden.bitwarden",
                "com.agilebits.onepassword", "com.google.android.apps.authenticator2", "se.seb.privatkund",
                "com.example.mybank", "com.google.android.apps.walletnfcrel" }) {
            assertTrue(pkg, Walls.denied(pkg, "", ""));
        }
        assertFalse(Walls.denied("com.android.settings", "Settings", ""));
        assertFalse(Walls.denied("com.sebastian.notes", "Notes", ""));
        assertTrue(Walls.denied("com.example.diary", "Diary", "diary"));
    }

    @Test
    public void unknownPasswordCallAndSignInRefuse() {
        assertNotNull(Walls.refuse("", "", NONE, false, false, ""));
        assertNotNull(Walls.refuse("com.android.settings", "", NONE, true, false, ""));
        assertNotNull(Walls.refuse("com.android.settings", "", NONE, false, true, ""));
        assertNotNull(Walls.refuse("com.android.chrome", "", Arrays.asList("Sign in"), false, false, ""));
        assertNotNull(Walls.refuse("com.android.chrome", "", Arrays.asList("Project X NDA"), false, false, ""));
        assertNull(Walls.refuse("com.android.settings", "Settings", Arrays.asList("Display", "Dark theme"), false, false, ""));
    }

    private static Marks.Action step(String what, String text, String label, String risk) {
        return new Marks.Action(null, what, 1, 1, 1, text, label, risk);
    }

    @Test
    public void theRiskIsJudgedOnThePhone() {
        Marks.Action tap = step("click", "", "", "");
        assertEquals("send", Walls.risk(tap, "Send", "", "com.example"));
        assertEquals("delete", Walls.risk(tap, "Ta bort", "", "com.example"));
        assertEquals("pay", Walls.risk(tap, "Köp", "", "com.example"));
        assertEquals("signin", Walls.risk(step("click", "", "", "send"), "Sign in with a key", "", "com.example"));
        assertEquals("delete", Walls.risk(tap, "OK", "delete the photo", "com.example"));
        assertEquals("send", Walls.risk(step("key", "Return", "", ""), "", "", "com.google.android.apps.messaging"));
        assertEquals("", Walls.risk(tap, "Dark theme", "turn on dark theme", "com.android.settings"));
        assertTrue(Walls.secretText("key " + "sk-" + "abcdefghijklmnopqrstuvwxyz"));
        assertFalse(Walls.secretText("Dark theme"));
    }
}
