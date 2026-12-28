import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

public class Lamps {
    private static final Object[] locks = {new Object(), new Object()};
    private static final Pattern route = Pattern.compile(
        "/lamps/([12])/(status|power/(on|off)|brightness/[0-9]{1,3}|saturation/[0-9]{1,3}|rgb/[0-9]{1,3}/[0-9]{1,3}/[0-9]{1,3})");

    private final Map<String, String> settings;
    private final BiFunction<String, String, Result> adapter;

    Lamps(Map<String, String> settings, BiFunction<String, String, Result> adapter) {
        this.settings = settings;
        this.adapter = adapter;
    }

    public static void main(String[] args) throws IOException {
        String address = System.getenv().getOrDefault("LISTEN_ADDRESS", "127.0.0.1");
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        var server = HttpServer.create(new InetSocketAddress(address, port), 32);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.createContext("/", new Lamps(System.getenv(), Lamps::send)::handle);
        server.start();
    }

    private static void reply(HttpExchange exchange, int code, String message) throws IOException {
        var body = ("{\"message\":\"" + message + "\"}\n").getBytes(StandardCharsets.UTF_8);
        respond(exchange, code, "application/json", body);
    }

    private static void respond(HttpExchange exchange, int code, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(code, body.length);
        exchange.getResponseBody().write(body);
    }

    void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var path = exchange.getRequestURI().getPath();
            if (path.equals("/health") && exchange.getRequestMethod().equals("GET")) {
                reply(exchange, 200, "ok");
                return;
            }
            if (path.equals("/") && exchange.getRequestMethod().equals("GET")) {
                respond(exchange, 200, "text/html; charset=utf-8", Files.readAllBytes(Path.of("index.html")));
                return;
            }
            var match = route.matcher(path);
            if (!match.matches()) {
                reply(exchange, 404, "Unknown lamp or command");
                return;
            }
            boolean reading = match.group(2).equals("status");
            String method = reading ? "GET" : "PUT";
            if (!exchange.getRequestMethod().equals(method)) {
                exchange.getResponseHeaders().set("Allow", method);
                reply(exchange, 405, "Use " + method);
                return;
            }
            var id = match.group(1);
            var command = match.group(2).split("/");
            if (!command[0].equals("power")) {
                int limit = command[0].equals("rgb") ? 255 : 100;
                for (int i = 1; i < command.length; i++) {
                    if (Integer.parseInt(command[i]) > limit) {
                        reply(exchange, 400, "Expected values from 0 to " + limit);
                        return;
                    }
                }
            }
            for (String field : new String[]{"ID", "IP", "KEY", "VERSION"}) {
                var key = "LAMP_" + id + "_" + field;
                if (settings.getOrDefault(key, "").isBlank()) {
                    reply(exchange, 503, "Configure " + key + " in .env");
                    return;
                }
            }
            Result result;
            synchronized (locks[Integer.parseInt(id) - 1]) {
                result = adapter.apply(id, match.group(2));
            }
            if (reading && result.code() == 0) {
                respond(exchange, 200, "application/json", result.output());
                return;
            }
            switch (result.code()) {
                case 0 -> reply(exchange, 200, "Command sent");
                case 2 -> reply(exchange, 409, "Set an RGB color before changing saturation");
                case 124 -> reply(exchange, 504, "Lamp timed out");
                default -> reply(exchange, 502, "Check lamp connection and settings");
            }
        }
    }

    record Result(int code, byte[] output) {}

    private static Result send(String id, String command) {
        try {
            var process = new ProcessBuilder("python3", "bulb.py", id, command)
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try {
                if (!process.waitFor(15, TimeUnit.SECONDS)) return new Result(124, null);
                return new Result(process.exitValue(), process.getInputStream().readAllBytes());
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            System.err.println("Could not start bulb adapter");
        }
        return new Result(1, null);
    }
}
