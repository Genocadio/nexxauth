package com.nexxserve.nexxauth.service.webhook;

import org.apache.hc.client5.http.SystemDefaultDnsResolver;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Looks a receiver's host up once, refuses it unless every address is public,
 * and hands the connection exactly those addresses. Checking in a separate
 * lookup before connecting would leave a window in which a hostile DNS server
 * could answer with an internal address the second time.
 */
final class PublicAddressDnsResolver extends SystemDefaultDnsResolver {

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        InetAddress[] addresses = super.resolve(host);
        for (InetAddress address : addresses) {
            if (!WebhookUrls.isPublic(address)) {
                throw new UnknownHostException(host + " does not resolve only to public addresses");
            }
        }
        return addresses;
    }
}
