package com.sahayak.common;

import jakarta.servlet.http.HttpServletRequest;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Collections;

/**
 * The visitor's own internet address, for limits that count per visitor.
 *
 * Every request reaches us through our own proxies (Cloudflare tunnel or Caddy,
 * then nginx), so the direct sender is always the same. Each proxy adds the
 * address it heard from to the END of the X-Forwarded-For header:
 *
 *   X-Forwarded-For: (anything the visitor typed), 49.36.10.20, 172.20.0.1
 *                                                  the visitor   our nginx
 *
 * So we read from the end and take the first address that isn't one of our own
 * private ones. The beginning can't be trusted: a visitor can write any address
 * there to look like somebody else.
 */
public final class ClientAddress {

    private ClientAddress() {
    }

    public static String of(HttpServletRequest request) {
        String[] hops = String.join(",", Collections.list(request.getHeaders("X-Forwarded-For"))).split(",");
        String address = request.getRemoteAddr();
        for (int i = hops.length - 1; i >= 0; i--) {
            InetAddress hop = parse(hops[i].strip());
            if (hop == null) {
                break; // not an address, so nothing to the left of it can be trusted
            }
            address = group(hop);
            if (!isPrivate(hop)) {
                break; // the visitor
            }
        }
        return address;
    }

    /** One home often gets a whole block of IPv6 addresses (a /64), so count the block as one visitor. */
    private static String group(InetAddress ip) {
        return ip instanceof Inet6Address
                ? "v6:" + java.util.HexFormat.of().formatHex(Arrays.copyOf(ip.getAddress(), 8))
                : ip.getHostAddress();
    }

    private static boolean isPrivate(InetAddress ip) {
        boolean uniqueLocalV6 = ip instanceof Inet6Address && (ip.getAddress()[0] & 0xFE) == 0xFC; // fc00::/7
        return ip.isLoopbackAddress() || ip.isSiteLocalAddress() || ip.isLinkLocalAddress()
                || ip.isAnyLocalAddress() || uniqueLocalV6;
    }

    /** Only plain addresses. A name would make Java ask the DNS, which a visitor must not be able to trigger. */
    private static InetAddress parse(String text) {
        boolean v4 = text.matches("\\d{1,3}(\\.\\d{1,3}){3}");
        boolean v6 = text.contains(":") && text.matches("[0-9a-fA-F:.]{2,45}");
        if (!v4 && !v6) {
            return null;
        }
        try {
            return InetAddress.getByName(text);
        } catch (UnknownHostException e) {
            return null;
        }
    }
}
