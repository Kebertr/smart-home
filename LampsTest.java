import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class LampsTest {
    private static final String STATUS = "{\"lamp\":2,\"on\":true,\"brightness\":40}";
    private final Map<String, String> settings = new HashMap<>();
    private final ConcurrentLinkedQueue<String> calls = new ConcurrentLinkedQueue<>();
    private final HttpClient client = HttpClient.newHttpClient();
    private HttpServer server;
    private volatile int exitCode;

    @BeforeEach
    void start() throws IOException {
        for (String lamp : new String[]{"1", "2"}) {
            for (String field : new String[]{"ID", "KEY", "IP", "VERSION"}) {
                settings.put("LAMP_" + lamp + "_" + field, "fake");
            }
        }
        var api = new Lamps(settings, (id, command) -> {
            calls.add(id + "/" + command);
            return new Lamps.Result(exitCode, STATUS.getBytes(StandardCharsets.UTF_8));
        });
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", api::handle);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        client.close();
    }

    private HttpResponse<String> request(String method, String path) throws Exception {
        var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5))
            .method(method, HttpRequest.BodyPublishers.noBody()).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void healthDoesNotContactLamps() throws Exception {
        var response = request("GET", "/health");
        assertEquals(200, response.statusCode());
        assertEquals("{\"message\":\"ok\"}", response.body().trim());
        assertTrue(calls.isEmpty());
    }

    @Test
    void returnsSelectedLampStatusWithoutCaching() throws Exception {
        var response = request("GET", "/lamps/2/status");
        assertEquals(200, response.statusCode());
        assertEquals(STATUS, response.body());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals("2/status", calls.remove());
    }

    @ParameterizedTest
    @CsvSource({"1,power/on", "2,power/off", "1,rgb/0/128/255",
                "2,brightness/0", "1,brightness/100", "2,saturation/75"})
    void forwardsCommandOnce(String id, String command) throws Exception {
        var response = request("PUT", "/lamps/" + id + "/" + command);
        assertEquals(200, response.statusCode());
        assertEquals(id + "/" + command, calls.remove());
        assertTrue(calls.isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"1/brightness/101,400", "2/saturation/101,400", "1/rgb/0/256/0,400",
                "3/status,404", "1/power/toggle,404", "2/rgb/0/0,404"})
    void rejectsInvalidInput(String path, int expected) throws Exception {
        assertEquals(expected, request("PUT", "/lamps/" + path).statusCode());
        assertTrue(calls.isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"GET,power/on,PUT", "PUT,status,GET"})
    void enforcesMethod(String method, String path, String allowed) throws Exception {
        var response = request(method, "/lamps/1/" + path);
        assertEquals(405, response.statusCode());
        assertEquals(allowed, response.headers().firstValue("Allow").orElseThrow());
        assertTrue(calls.isEmpty());
    }

    @Test
    void identifiesMissingSetting() throws Exception {
        settings.remove("LAMP_2_KEY");
        var response = request("GET", "/lamps/2/status");
        assertEquals(503, response.statusCode());
        assertTrue(response.body().contains("LAMP_2_KEY"));
        assertTrue(calls.isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"1,502", "2,409", "124,504"})
    void mapsAdapterErrors(int code, int expected) throws Exception {
        exitCode = code;
        assertEquals(expected, request("PUT", "/lamps/1/saturation/60").statusCode());
    }
}
