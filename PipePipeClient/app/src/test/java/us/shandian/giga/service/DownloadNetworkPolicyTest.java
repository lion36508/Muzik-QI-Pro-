package us.shandian.giga.service;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DownloadNetworkPolicyTest {

    @Test
    public void unavailableNetworkAlwaysBlocksDownloads() {
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.Unavailable, false, false));
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.Unavailable, true, false));
    }

    @Test
    public void wifiOnlyAllowsWifiAndBlocksEveryNonWifiNetwork() {
        assertFalse(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.WifiOperating, true, false));
        assertFalse(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.WifiMeteredOperating, true, false));
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.Operating, true, false));
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.MeteredOperating, true, false));
    }

    @Test
    public void pauseOnMeteredBlocksMeteredWifiAndMobileOnly() {
        assertFalse(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.WifiOperating, false, true));
        assertFalse(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.Operating, false, true));
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.WifiMeteredOperating, false, true));
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.MeteredOperating, false, true));
    }

    @Test
    public void wifiOnlyAndPauseOnMeteredAreIndependentPolicies() {
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.WifiMeteredOperating, true, true));
        assertFalse(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.WifiOperating, true, true));
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.Operating, true, false));
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.MeteredOperating, false, true));
    }

    @Test
    public void unmeteredNonWifiIsAllowedOnlyWhenWifiOnlyIsOff() {
        assertFalse(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.Operating, false, false));
        assertTrue(DownloadManager.isNetworkRestricted(
                DownloadManager.NetworkState.Operating, true, false));
    }
}
