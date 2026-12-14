package cn.winnerclub.assistant.pilot;

import java.net.URI;

/** Pure Java policy shared by Android and the dependency-free tests. */
public final class HostPolicy {
    private HostPolicy() {}

    public static String canonicalOrigin(String text) {
        try {
            String value = text.trim();
            if (!value.contains("://")) value = "https://" + value;
            URI uri = new URI(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || (uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !uri.getRawPath().equals("/"))) {
                throw new IllegalArgumentException();
            }
            String host = uri.getHost();
            if (!privateIPv4(host)) throw new IllegalArgumentException();
            int port = uri.getPort();
            if (port == 0 || port > 65535 || port < -1 || uri.getRawAuthority().endsWith(":")) throw new IllegalArgumentException();
            return "https://" + host + ((port == -1 || port == 443) ? "" : ":" + port);
        } catch (Exception error) {
            throw new IllegalArgumentException("请填写主机私网 IPv4 的 HTTPS 地址及端口，例如 https://192.168.1.20:8088；不要填写账号、路径或令牌。");
        }
    }

    public static boolean privateIPv4(String host) {
        if (host == null || !host.matches("[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+")) return false;
        String[] parts = host.split("\\.");
        int[] numbers = new int[4];
        for (int i=0; i<4; i++) {
            if (parts[i].length()>3 || (parts[i].length()>1 && parts[i].startsWith("0"))) return false;
            numbers[i] = Integer.parseInt(parts[i]);
            if (numbers[i]>255) return false;
        }
        return numbers[0]==10 || (numbers[0]==172 && numbers[1]>=16 && numbers[1]<=31)
                || (numbers[0]==192 && numbers[1]==168) || (numbers[0]==100 && numbers[1]>=64 && numbers[1]<=127);
    }

    public static boolean sameOrigin(String origin, String url) {
        try {
            URI base = new URI(origin), target = new URI(url);
            return target.getRawUserInfo()==null && "https".equalsIgnoreCase(target.getScheme())
                    && base.getHost().equals(target.getHost()) && port(base)==port(target);
        } catch (Exception error) { return false; }
    }

    private static int port(URI uri) { return uri.getPort()==-1 ? 443 : uri.getPort(); }
}
