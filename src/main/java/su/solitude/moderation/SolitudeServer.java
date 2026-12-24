package su.solitude.moderation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

import java.util.Locale;
import java.util.regex.Pattern;

final class SolitudeServer {
    private static final String HOST = "42.solitude.su";
    private static final String OLD_HOST = "mc.solitude.su";
    private static final Pattern SOLITUDE_DOMAIN = Pattern.compile("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)*solitude\\.su");
    private static final int PORT = 25565;

    static boolean isCurrent(Minecraft client) {
        ServerData server = client.getCurrentServer();
        return server != null && isProjectHost(host(server.ip));
    }

    static String game(Minecraft client) {
        if (!isCurrent(client) || client.getConnection() == null) return "";
        String location = ServerLocation.current(client);
        return ServerLocation.playable(location) ? location : "";
    }

    static boolean isProjectHost(String host) {
        return host.equals("mineshield.su") || host.equals("solitime.online") || SOLITUDE_DOMAIN.matcher(host).matches();
    }

    private static String host(String address) {
        ServerAddress parsed = ServerAddress.parseString(address.strip());
        if (parsed.getPort() != PORT) return "";
        String host = parsed.getHost().toLowerCase(Locale.ROOT);
        return host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
    }

    static void pin(Minecraft client) {
        ServerList servers = new ServerList(client);
        servers.load();

        // An alias is a valid connection, but only the primary address belongs at the top.
        int index = -1, legacy = -1;
        for (int i = 0; i < servers.size(); i++) {
            ServerData entry = servers.get(i);
            String host = host(entry.ip);
            if (HOST.equals(host)) {
                index = i;
                break;
            }
            if (legacy < 0 && OLD_HOST.equals(host) && "Solitude".equals(entry.name)) legacy = i;
        }
        if (index == 0) return;
        if (index < 0) {
            index = servers.size();
            if (legacy >= 0) {
                index = legacy;
                servers.get(index).ip = HOST;
            } else if (servers.unhide(HOST) == null && servers.unhide(HOST + ":" + PORT) == null) {
                servers.add(new ServerData("Solitude", HOST, ServerData.Type.OTHER), false);
            }
        }

        ServerData solitude = servers.get(index);
        for (int position = index; position > 0; position--) {
            servers.replace(position, servers.get(position - 1));
        }
        servers.replace(0, solitude);
        servers.save();
    }
}
