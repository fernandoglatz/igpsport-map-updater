package io.github.fernandoglatz.igpsmap.net;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** Tiny local HTTP server for tests. Records every request. */
public final class StubServer implements AutoCloseable {

    public record Request(String method, String path, String userAgent, String range) {
    }

    private static final char[] KEYSTORE_PASSWORD = "changeit".toCharArray();

    private final HttpServer server;
    private final String scheme;
    private final SSLContext sslContext;
    public final List<Request> requests = new CopyOnWriteArrayList<>();

    public StubServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        scheme = "http";
        sslContext = null;
        server.start();
    }

    private StubServer(SSLContext context) throws IOException {
        HttpsServer https = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        https.setHttpsConfigurator(new HttpsConfigurator(context));
        server = https;
        scheme = "https";
        sslContext = context;
        server.start();
    }

    /**
     * HTTPS server with a throwaway self-signed certificate for 127.0.0.1 and localhost, made with
     * the JDK's keytool in {@code workDir}. Clients must use {@link #sslContext()} to trust it.
     */
    public static StubServer https(Path workDir) throws IOException {
        Path keystore = workDir.resolve("stub-server.p12");
        String keytool = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool").toString();
        Process process = new ProcessBuilder(keytool, "-genkeypair", "-alias", "stub", "-keyalg", "RSA",
                "-keysize", "2048", "-validity", "2", "-dname", "CN=localhost",
                "-ext", "SAN=ip:127.0.0.1,dns:localhost", "-storetype", "PKCS12",
                "-keystore", keystore.toString(), "-storepass", new String(KEYSTORE_PASSWORD))
                .redirectErrorStream(true).redirectOutput(workDir.resolve("keytool.log").toFile()).start();
        try {
            if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0) {
                process.destroyForcibly();
                throw new IOException("keytool failed: " + Files.readString(workDir.resolve("keytool.log")));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while running keytool", e);
        }
        try (InputStream in = Files.newInputStream(keystore)) {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(in, KEYSTORE_PASSWORD);
            KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(store, KEYSTORE_PASSWORD);
            TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(store);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(keys.getKeyManagers(), trust.getTrustManagers(), null);
            return new StubServer(context);
        } catch (GeneralSecurityException e) {
            throw new IOException("Cannot set up the test certificate", e);
        }
    }

    /** The context that trusts this HTTPS server's certificate; null for a plain HTTP server. */
    public SSLContext sslContext() {
        return sslContext;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public StubServer handle(String path, HttpHandler handler) {
        server.createContext(path, exchange -> {
            requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("User-Agent"),
                    exchange.getRequestHeaders().getFirst("Range")));
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
        return this;
    }

    public URI uri(String path) {
        return URI.create(scheme + "://127.0.0.1:" + port() + path);
    }

    public static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        if ("HEAD".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /**
     * Serves {@code whole}, honouring a single {@code Range: bytes=a-b}, {@code bytes=a-} or
     * {@code bytes=-n} header with 206 and Content-Range like a static file server does.
     */
    public static void sendRange(HttpExchange exchange, byte[] whole) throws IOException {
        String range = exchange.getRequestHeaders().getFirst("Range");
        java.util.regex.Matcher m = range == null ? null
                : java.util.regex.Pattern.compile("bytes=(\\d*)-(\\d*)").matcher(range.trim());
        if (m == null || !m.matches() || (m.group(1).isEmpty() && m.group(2).isEmpty())) {
            send(exchange, 200, whole);
            return;
        }
        long from;
        long to;
        if (m.group(1).isEmpty()) {
            from = Math.max(0, whole.length - Long.parseLong(m.group(2)));
            to = whole.length - 1;
        } else {
            from = Long.parseLong(m.group(1));
            to = m.group(2).isEmpty() ? whole.length - 1 : Math.min(Long.parseLong(m.group(2)), whole.length - 1);
        }
        if (from >= whole.length || from > to) {
            exchange.getResponseHeaders().add("Content-Range", "bytes */" + whole.length);
            send(exchange, 416, new byte[0]);
            return;
        }
        exchange.getResponseHeaders().add("Content-Range", "bytes " + from + "-" + to + "/" + whole.length);
        send(exchange, 206, java.util.Arrays.copyOfRange(whole, (int) from, (int) to + 1));
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
