package com.psthetech.swara.ui.sharing;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.psthetech.swara.lan.LanLibrary;

import org.junit.Test;

public class LanPairingAddressTest {

    @Test
    public void acceptsTheExistingLocalAddressFormats() {
        assertTrue(LanLibrary.Peer.isValidAddress(" 192.168.0.12 "));
        assertTrue(LanLibrary.Peer.isValidAddress("10.0.0.4"));
        assertTrue(LanLibrary.Peer.isValidAddress("172.16.0.1"));
    }

    @Test
    public void rejectsInvalidAndUnsupportedAddressesBeforeConnecting() {
        assertFalse(LanLibrary.Peer.isValidAddress(""));
        assertFalse(LanLibrary.Peer.isValidAddress("192.168.0.256"));
        assertFalse(LanLibrary.Peer.isValidAddress("192.168.0.12:5100"));
        assertFalse(LanLibrary.Peer.isValidAddress("example.com"));
        assertFalse(LanLibrary.Peer.isValidAddress("8.8.8.8"));
    }
}
