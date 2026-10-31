package cepaberto;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class ApiTest {
    private static int assertions;
    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        AtomicReference<String> body = new AtomicReference<>("{\"cep\":\"01001000\",\"complemento\":\"lado ímpar\"}");
        AtomicReference<String> request = new AtomicReference<>();
        AtomicInteger status = new AtomicInteger(200);
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            check("Token token=test-token".equals(exchange.getRequestHeaders().getFirst("Authorization")), "Authentication");
            String encoded = exchange.getRequestMethod().equals("POST")
                    ? new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)
                    : exchange.getRequestURI().getRawQuery();
            request.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " " + encoded);
            byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Retry-After", "86400");
            exchange.sendResponseHeaders(status.get(), bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        try {
            Api api = new Api("test-token", URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"));
            Api.Cep cep = api.searchByCep("01001000").orElseThrow();
            check(cep.cep.equals("01001000"), "Leading zero");
            check(cep.latitude == null && cep.longitude == null && cep.altitude == null, "Missing coordinates remain null");
            check(cep.complemento.equals("lado ímpar"), "Complemento");
            check(request.get().equals("GET /cep cep=01001000"), "CEP request");
            body.set("{}");
            check(api.searchByCep("99999999").isEmpty(), "Not found is Optional.empty");
            body.set("{\"cep\":\"01001000\",\"latitude\":\"-23.5\",\"longitude\":\"-46.6\"}");
            check(api.searchNearest("-23.5", "-46.6").orElseThrow().latitude == -23.5, "Decimal strings deserialize");
            check(request.get().startsWith("GET /nearest "), "Nearest endpoint");
            api.searchByAddress("SP", "São Paulo", "Praça & Rua", "Sé");
            String encoded = request.get();
            check(encoded.startsWith("GET /address "), "Address endpoint");
            check(encoded.contains("%26"), "Escape ampersand inside parameter");
            check(URLDecoder.decode(encoded, StandardCharsets.UTF_8).contains("cidade=São Paulo&logradouro=Praça & Rua"), "UTF-8 query");
            api.searchByAddress("SP", "São Paulo", null, null);
            check(!request.get().contains("logradouro"), "Omit optional street");
            int before = calls.get();
            try { api.searchByAddress("SP", "São Paulo", null, "Sé"); throw new AssertionError("bairro without street accepted"); }
            catch (IllegalArgumentException expected) { check(calls.get() == before, "Invalid address sends no request"); }
            body.set("[]");
            check(api.searchCities("AM").isJsonArray(), "Cities list");
            check(request.get().equals("GET /cities estado=AM"), "Cities endpoint");
            body.set("[\"01001000\"]");
            check(api.updateCeps("01001000,41400120").getAsJsonArray().get(0).getAsString().equals("01001000"), "Update strings");
            check(request.get().equals("POST /update ceps=01001000%2C41400120"), "POST form");
            for (int code : new int[]{400, 401, 403, 429}) {
                status.set(code);
                body.set("Error in plain text");
                before = calls.get();
                try { api.searchByCep("01001000"); throw new AssertionError("HTTP error ignored"); }
                catch (Api.ApiException error) {
                    check(error.status == code && error.retryAfter.equals("86400"), "Preserve status and Retry-After");
                    check(calls.get() == before + 1, "No automatic retries");
                }
            }
            status.set(200);
            body.set("<html>bad gateway</html>");
            try { api.searchByCep("01001000"); throw new AssertionError("Malformed success accepted"); }
            catch (java.io.IOException expected) { check(true, "Malformed JSON fails"); }
            System.out.println("Java: " + assertions + " assertions passed");
        } finally {
            server.stop(0);
        }
    }
}
