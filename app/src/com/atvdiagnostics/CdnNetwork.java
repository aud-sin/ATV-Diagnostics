package com.atvdiagnostics;

import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URL;
import java.io.IOException;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import javax.net.ssl.HttpsURLConnection;

/** Local route evidence. Never resolves media hostnames or inspects proxy traffic. */
final class CdnNetwork {
    final Network network;
    final Set<InetAddress> addresses;
    final boolean direct;
    private final String fingerprint;
    private CdnNetwork(Network network, Set<InetAddress> addresses, boolean direct, String fingerprint) {
        this.network = network; this.addresses = addresses; this.direct = direct; this.fingerprint = fingerprint;
    }
    static CdnNetwork read(ConnectivityManager manager) {
        try {
            Network network = manager.getActiveNetwork();
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            LinkProperties links = manager.getLinkProperties(network);
            if (network != null && caps != null && links != null) {
                Set<InetAddress> addresses = new HashSet<>();
                for (LinkAddress address : links.getLinkAddresses()) addresses.add(address.getAddress());
                boolean direct = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                        || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                    && manager.getDefaultProxy() == null && links.getHttpProxy() == null;
                for (Network candidate : manager.getAllNetworks()) {
                    NetworkCapabilities other = manager.getNetworkCapabilities(candidate);
                    if (other != null && other.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) direct = false;
                }
                String fingerprint = links.getInterfaceName() + "|" + links.getRoutes() + "|" + links.getDnsServers()
                    + "|" + links.getHttpProxy() + "|" + manager.getDefaultProxy();
                return new CdnNetwork(network, addresses, direct, fingerprint);
            }
        } catch (RuntimeException ignored) { }
        return new CdnNetwork(null, new HashSet<>(), false, "");
    }
    boolean qualifies(CdnConnectionState.Observation observation) {
        return CdnEvidence.geoIpEligible(observation, direct, addresses);
    }
    HttpsURLConnection open(URL url) throws IOException {
        if (!direct || network == null) throw new IOException("route unavailable");
        return (HttpsURLConnection) network.openConnection(url, Proxy.NO_PROXY);
    }
    @Override public boolean equals(Object other) {
        if (!(other instanceof CdnNetwork)) return false;
        CdnNetwork x = (CdnNetwork) other;
        return Objects.equals(network, x.network) && addresses.equals(x.addresses) && direct == x.direct
            && fingerprint.equals(x.fingerprint);
    }
    @Override public int hashCode() { return Objects.hash(network, addresses, direct, fingerprint); }
}
