package cn.winnerclub.assistant.pilot;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import javax.net.ssl.SSLException;

/** Only explicit routes for one paired host; never replays a business POST. */
public final class RoutePolicy {
    private RoutePolicy() {}

    public interface Probe { void verify(String origin) throws Exception; }

    public static final class Unreachable extends IOException {
        Unreachable(String details, Exception primary) {
            super("已配对地址均未连接。\n" + details, primary);
        }
    }

    public static List<String> validate(List<String> supplied) {
        if (supplied == null || supplied.isEmpty() || supplied.size() > 4) {
            throw new IllegalArgumentException("主机连接地址须1至4个");
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String value : supplied) unique.add(HostPolicy.canonicalOrigin(value));
        return new ArrayList<>(unique);
    }

    public static String select(List<String> supplied, Probe probe) throws Exception {
        List<String> routes = validate(supplied);
        StringBuilder details = new StringBuilder();
        Exception primary = null;
        for (String origin : routes) {
            try {
                probe.verify(origin);
                return origin;
            } catch (Exception error) {
                if (primary == null || (!(primary instanceof SSLException) && error instanceof SSLException)) {
                    primary = error;
                }
                if (details.length() > 0) details.append("\n");
                details.append(origin).append("：").append(describe(error));
            }
        }
        throw new Unreachable(details.toString(), primary);
    }

    private static String describe(Exception error) {
        if (error instanceof SSLException) return "HTTPS 信任或证书地址验证失败";
        if (error instanceof SocketTimeoutException) return "连接超时";
        if (error instanceof ConnectException || error instanceof NoRouteToHostException) return "端口或网络不可达";
        return error.getMessage() == null ? "无法连接" : error.getMessage();
    }
}
