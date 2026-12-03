package cl.radiojugoseo.api_gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class GatewayIntegracionTest {

    private static final AtomicInteger SOLICITUDES_TIENDA = new AtomicInteger();
    private static final HttpServer USUARIOS = servidor("usuarios", new AtomicInteger());
    private static final HttpServer PROGRAMAS = servidor("programas", new AtomicInteger());
    private static final HttpServer TIENDA = servidor("tienda", SOLICITUDES_TIENDA);
    private static boolean programasDetenido;

    @LocalServerPort
    int puerto;

    private final HttpClient cliente = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    @DynamicPropertySource
    static void destinos(DynamicPropertyRegistry registro) {
        // Solo sustituye destinos; las rutas y predicados son los de produccion.
        registro.add("GATEWAY_USUARIOS_URI", () -> direccion(USUARIOS));
        registro.add("GATEWAY_PROGRAMAS_URI", () -> direccion(PROGRAMAS));
        registro.add("GATEWAY_TIENDA_URI", () -> direccion(TIENDA));
    }

    private static String direccion(HttpServer servidor) {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    private static HttpServer servidor(String nombre, AtomicInteger contador) {
        try {
            HttpServer servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            servidor.createContext("/", intercambio -> responder(intercambio, nombre, contador));
            servidor.start();
            return servidor;
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo iniciar el servidor de prueba", e);
        }
    }

    private static void responder(HttpExchange intercambio, String servicio,
                                  AtomicInteger contador) throws IOException {
        try {
            contador.incrementAndGet();
            String ruta = intercambio.getRequestURI().getPath();
            String metodo = intercambio.getRequestMethod();
            String cuerpo = new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String auth = intercambio.getRequestHeaders().getFirst("Authorization");
            int estado = 200;
            if (ruta.equals("/api/v1/usuarios/99999")) estado = 404;
            else if (ruta.equals("/api/v1/pedidos/99999/estado")) estado = 409;
            else if (ruta.equals("/api/v1/programas/no-disponible")) estado = 503;
            else if (metodo.equals("POST") && ruta.equals("/api/v1/pedidos")) estado = 201;
            else if (metodo.equals("DELETE")) estado = 204;

            byte[] respuesta = (servicio + "|" + metodo + "|" + intercambio.getRequestURI()
                    + "|" + (auth == null ? "" : auth) + "|" + cuerpo).getBytes(StandardCharsets.UTF_8);
            intercambio.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
            if (estado == 204) {
                intercambio.sendResponseHeaders(estado, -1);
            } else {
                intercambio.sendResponseHeaders(estado, respuesta.length);
                intercambio.getResponseBody().write(respuesta);
            }
        } finally {
            intercambio.close();
        }
    }

    private HttpRequest.Builder peticion(String ruta) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + puerto + ruta))
                .timeout(Duration.ofSeconds(15));
    }

    private HttpResponse<String> enviar(String metodo, String ruta, String cuerpo, String token)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = peticion(ruta);
        if (token != null) builder.header("Authorization", token);
        if (cuerpo != null) builder.header("Content-Type", "application/json");
        builder.method(metodo, cuerpo == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(cuerpo));
        return cliente.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "POST;/api/v1/auth/login;usuarios",
        "GET;/api/v1/usuarios;usuarios",
        "GET;/api/v1/programas/ahora;programas",
        "GET;/api/v1/transmisiones?estado=EN_VIVO;programas",
        "GET;/api/v1/productos;tienda",
        "GET;/api/v1/carrito;tienda",
        "GET;/api/v1/pedidos/mios;tienda"
    })
    void dirigeCadaRutaAlServicioCorrecto(String metodo, String ruta, String servicio) throws Exception {
        String cuerpo = metodo.equals("POST") ? "{\"prueba\":true}" : null;
        HttpResponse<String> respuesta = enviar(metodo, ruta, cuerpo, null);
        assertEquals(200, respuesta.statusCode());
        assertEquals(servicio + "|" + metodo + "|" + ruta + "||" + (cuerpo == null ? "" : cuerpo),
                respuesta.body());
    }

    @Test
    void conservaMetodosCuerposYAuthorization() throws Exception {
        String token = "Bearer jwt-ficticio-solo-testing";
        String compra = "{\"articulos\":[{\"productoId\":1,\"cantidad\":2,\"precioUnitario\":6990}]}";
        var post = enviar("POST", "/api/v1/pedidos", compra, token);
        assertEquals(201, post.statusCode());
        assertEquals("tienda|POST|/api/v1/pedidos|" + token + "|" + compra, post.body());

        String cantidad = "{\"cantidad\":2}";
        var put = enviar("PUT", "/api/v1/carrito/items/1", cantidad, token);
        assertEquals(200, put.statusCode());
        assertEquals("tienda|PUT|/api/v1/carrito/items/1|" + token + "|" + cantidad, put.body());

        String estado = "{\"estado\":\"PREPARANDO\"}";
        var patch = enviar("PATCH", "/api/v1/pedidos/42/estado", estado, token);
        assertEquals(200, patch.statusCode());
        assertEquals("tienda|PATCH|/api/v1/pedidos/42/estado|" + token + "|" + estado, patch.body());

        var delete = enviar("DELETE", "/api/v1/carrito/items/1", null, token);
        assertEquals(204, delete.statusCode());
        assertEquals("", delete.body());
    }

    @Test
    void conservaErroresDelServicioDestino() throws Exception {
        var noEncontrado = enviar("GET", "/api/v1/usuarios/99999", null, null);
        assertEquals(404, noEncontrado.statusCode());
        assertEquals("usuarios|GET|/api/v1/usuarios/99999||", noEncontrado.body());
        var conflicto = enviar("PATCH", "/api/v1/pedidos/99999/estado", "{}", null);
        assertEquals(409, conflicto.statusCode());
        assertEquals("tienda|PATCH|/api/v1/pedidos/99999/estado||{}", conflicto.body());
        var noDisponible = enviar("GET", "/api/v1/programas/no-disponible", null, null);
        assertEquals(503, noDisponible.statusCode());
        assertEquals("programas|GET|/api/v1/programas/no-disponible||", noDisponible.body());
    }

    private HttpResponse<String> preflight(String origen) throws Exception {
        var solicitud = peticion("/api/v1/pedidos/42/estado")
                .header("Origin", origen)
                .header("Access-Control-Request-Method", "PATCH")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
        return cliente.send(solicitud, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void corsPermiteReactYPatchSinReenviarPreflight() throws Exception {
        int antes = SOLICITUDES_TIENDA.get();
        for (String origen : new String[]{"http://localhost:5173", "http://127.0.0.1:5173"}) {
            var respuesta = preflight(origen);
            assertEquals(200, respuesta.statusCode());
            assertEquals(java.util.List.of(origen), respuesta.headers().allValues("Access-Control-Allow-Origin"));
            String metodos = respuesta.headers().firstValue("Access-Control-Allow-Methods").orElse("");
            for (String metodo : new String[]{"GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"}) {
                assertTrue(java.util.Arrays.asList(metodos.replace(" ", "").split(",")).contains(metodo), metodo);
            }
            String headers = respuesta.headers().firstValue("Access-Control-Allow-Headers").orElse("")
                    .toLowerCase(java.util.Locale.ROOT);
            assertTrue(headers.contains("authorization"));
            assertTrue(headers.contains("content-type"));
        }
        assertEquals(antes, SOLICITUDES_TIENDA.get());
    }

    @Test
    void corsBloqueaOrigenNoAutorizado() throws Exception {
        int antes = SOLICITUDES_TIENDA.get();
        var respuesta = preflight("https://origen-no-autorizado.invalid");
        assertEquals(403, respuesta.statusCode());
        assertTrue(respuesta.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
        assertEquals(antes, SOLICITUDES_TIENDA.get());
    }

    @Test
    void devuelve404ParaRutaNoConfigurada() throws Exception {
        assertEquals(404, enviar("GET", "/api/v1/ruta-inexistente", null, null).statusCode());
    }

    @Test
    @Order(Integer.MAX_VALUE)
    void informaErrorSiElServicioEstaDetenido() throws Exception {
        PROGRAMAS.stop(0);
        programasDetenido = true;
        int estado = enviar("GET", "/api/v1/programas", null, null).statusCode();
        assertTrue(estado >= 500 && estado < 600, "Se esperaba un error 5xx, recibido: " + estado);
    }

    @AfterAll
    static void cerrarServidores() {
        USUARIOS.stop(0);
        if (!programasDetenido) PROGRAMAS.stop(0);
        TIENDA.stop(0);
    }
}
