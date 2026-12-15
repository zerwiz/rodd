package org.zerwiz.rodd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class OriginsTest {

    private static final String OWN = "https://rodd.example.test/app";

    @Test
    public void theAppsOwnPageMayUseTheMicrophone() {
        assertTrue(Origins.same("https://rodd.example.test/", OWN));
        assertTrue(Origins.same("https://RODD.example.test:443", OWN));
    }

    @Test
    public void everyOtherOriginIsRefused() {
        assertFalse(Origins.same("https://evil.example.test/", OWN));
        assertFalse(Origins.same("https://rodd.example.test.evil.test/", OWN));
        assertFalse(Origins.same("http://rodd.example.test/", OWN));
        assertFalse(Origins.same("https://rodd.example.test:8443/", OWN));
        assertFalse(Origins.same("", OWN));
        assertFalse(Origins.same(null, OWN));
        assertFalse(Origins.same("not a url", OWN));
    }
}
