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

    @Test
    public void theRiskIsJudgedOnThePhone() {
        assertEquals("send", Walls.risk("Send", ""));
        assertEquals("delete", Walls.risk("Ta bort", ""));
        assertEquals("pay", Walls.risk("Pay now", ""));
        assertEquals("signin", Walls.risk("Sign in with a key", "send"));
        assertEquals("", Walls.risk("Dark theme", null));
        assertTrue(Walls.secretText("key " + "sk-" + "abcdefghijklmnopqrstuvwxyz"));
        assertFalse(Walls.secretText("Dark theme"));
    }
}
