// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The answer of another machine is read with a limit on its size and a limit on the time of the WHOLE answer. Each test runs
 * against a real server on this computer that misbehaves in one way; "gone" means the server saw its connection closed, so the client
 * stopped reading and did not just stop waiting.
 */
class BoundedHttpTest {

    private static final Duration SOON = Duration.ofMillis(400);
    private static final long NEVER_SEEN_MORE = 64L * 1024 * 1024;

    private final HttpClient client = HttpClient.newHttpClient();
    private final List<HttpServer> servers = new ArrayList<>();

    @AfterEach
    void stop() {
        servers.forEach(server -> server.stop(0));
    }

    /** A server on this computer: its address, the bytes it wrote, and a latch that opens when a write found the client gone. */
    private record Peer(String url, AtomicLong sent, CountDownLatch gone) {
    }

    /** A server whose one path answers as {@code body} says, until the client is gone. */
    private Peer serving(Body body) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicLong sent = new AtomicLong();
        CountDownLatch gone = new CountDownLatch(1);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            try {
                body.write(exchange, sent);
            } catch (IOException | InterruptedException e) {
                gone.countDown();
            } finally {
                exchange.close();
            }
        });
        server.start();
        servers.add(server);
        return new Peer("http://127.0.0.1:" + server.getAddress().getPort() + "/", sent, gone);
    }

    private interface Body {
        void write(HttpExchange exchange, AtomicLong sent) throws IOException, InterruptedException;
    }

    /** The headers, then a thousand bytes at a time without an end. */
    private Body endless() {
        return (exchange, sent) -> {
            exchange.sendResponseHeaders(200, 0);
            OutputStream out = exchange.getResponseBody();
            byte[] page = "x".repeat(1000).getBytes(StandardCharsets.UTF_8);
            while (true) {
                out.write(page);
                sent.addAndGet(page.length);
            }
        };
    }

    /** The headers at once, then one byte every {@code pause} ms for {@code bytes} bytes: no pause is long, and the answer never seems to stall. */
    private Body dripping(int bytes, int pause) {
        return (exchange, sent) -> {
            exchange.sendResponseHeaders(200, 0);
            OutputStream out = exchange.getResponseBody();
            for (int i = 0; i != bytes; i++) {
                out.write('x');
                out.flush();
                Thread.sleep(pause);
            }
        };
    }

    private static HttpRequest get(Peer peer) {
        return HttpRequest.newBuilder(URI.create(peer.url())).GET().build();
    }

    @Test
    void anAnswerWithinTheLimitsIsReadAsItIs_whateverItsStatus() throws Exception {
        Peer ok = serving((exchange, sent) -> {
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=ISO-8859-1");
            byte[] text = "gr\u00fc\u00dfe".getBytes(StandardCharsets.ISO_8859_1);
            exchange.sendResponseHeaders(404, text.length);
            exchange.getResponseBody().write(text);
        });

        HttpResponse<String> named = BoundedHttp.send(client, get(ok), 100, Duration.ofSeconds(5));
        assertThat(named.statusCode()).as("a refusal is an answer: the caller judges the status").isEqualTo(404);
        assertThat(named.body()).as("the character set the answer names").isEqualTo("gr\u00fc\u00dfe");
        assertThat(BoundedHttp.send(client, get(ok), 100, Duration.ofSeconds(5), StandardCharsets.UTF_8).body())
                .as("the character set the caller names").isNotEqualTo("gr\u00fc\u00dfe");
        assertThat(BoundedHttp.sendAsync(client, get(ok), 5, Duration.ofSeconds(5)).get(5, TimeUnit.SECONDS).body())
                .as("exactly the limit is still an answer").isEqualTo("gr\u00fc\u00dfe");
    }

    @Test
    void anAnswerPastTheLimitIsRefused_andTheStreamStopsThere() throws Exception {
        Peer endless = serving(endless());

        assertThatThrownBy(() -> BoundedHttp.send(client, get(endless), 100_000, Duration.ofSeconds(10)))
                .isInstanceOf(BoundedHttp.TooLarge.class).hasMessage("the answer is larger than 100000 bytes");

        assertThat(endless.gone().await(5, TimeUnit.SECONDS)).as("the server saw its connection closed").isTrue();
        long after = endless.sent().get();
        Thread.sleep(300);
        assertThat(endless.sent().get()).as("nothing more is written once it is closed").isEqualTo(after);
        assertThat(after).as("what the server could write before it noticed, buffers included").isLessThan(NEVER_SEEN_MORE);
    }

    @Test
    void aPeerThatSendsAByteAtATimeIsStoppedByTheTimeOfTheWholeAnswer() throws Exception {
        Peer drip = serving(dripping(200, 100));
        long started = System.nanoTime();

        assertThatThrownBy(() -> BoundedHttp.send(client, get(drip), 1_000_000, SOON))
                .isInstanceOf(HttpTimeoutException.class).hasMessage("no complete answer within PT0.4S");

        assertThat(Duration.ofNanos(System.nanoTime() - started)).as("it ended at the deadline, not when the peer did")
                .isLessThan(Duration.ofSeconds(5));
        assertThat(drip.gone().await(5, TimeUnit.SECONDS)).as("and the connection was closed").isTrue();
    }

    @Test
    void theTimeOfTheRequestEndsWithTheHeaders_soItIsNotTheTimeOfTheAnswer() throws Exception {
        Peer drip = serving(dripping(10, 100));
        HttpRequest hasty = HttpRequest.newBuilder(URI.create(drip.url())).timeout(Duration.ofMillis(300)).GET().build();
        long started = System.nanoTime();

        HttpResponse<String> plain = client.send(hasty, HttpResponse.BodyHandlers.ofString());

        assertThat(plain.body()).as("the JDK's own timeout let a slow answer through whole").isEqualTo("x".repeat(10));
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isGreaterThan(Duration.ofMillis(600));
        assertThatThrownBy(() -> BoundedHttp.send(client, hasty, 1000, Duration.ofMillis(300)))
                .as("the same call through the helper").isInstanceOf(HttpTimeoutException.class);
    }

    @Test
    void aPeerThatNeverAnswersIsStoppedAtTheSameDeadline() throws Exception {
        Peer silent = serving((exchange, sent) -> Thread.sleep(10_000));
        long started = System.nanoTime();

        assertThatThrownBy(() -> BoundedHttp.send(client, get(silent), 1000, SOON)).isInstanceOf(HttpTimeoutException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void theAsyncCallFailsTheSameWay_andCancellingItClosesTheConnection() throws Exception {
        Peer endless = serving(endless());
        CompletableFuture<HttpResponse<String>> large = BoundedHttp.sendAsync(client, get(endless), 50_000, Duration.ofSeconds(10));
        assertThatThrownBy(() -> large.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                .cause().isInstanceOf(BoundedHttp.TooLarge.class);
        assertThat(endless.gone().await(5, TimeUnit.SECONDS)).isTrue();

        Peer drip = serving(dripping(200, 100));
        CompletableFuture<HttpResponse<String>> slow = BoundedHttp.sendAsync(client, get(drip), 1_000_000, SOON);
        assertThatThrownBy(() -> slow.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                .cause().isInstanceOf(HttpTimeoutException.class);
        assertThat(drip.gone().await(5, TimeUnit.SECONDS)).isTrue();

        Peer another = serving(dripping(200, 100));
        CompletableFuture<HttpResponse<String>> dropped = BoundedHttp.sendAsync(client, get(another), 1_000_000, Duration.ofSeconds(30));
        Thread.sleep(300);
        assertThat(dropped.cancel(true)).isTrue();
        assertThat(another.gone().await(5, TimeUnit.SECONDS)).as("cancelling the future closed the connection").isTrue();
        assertThatThrownBy(dropped::join).isInstanceOf(CancellationException.class);
    }

    @Test
    void aCallerThatIsInterruptedCancelsTheExchange() throws Exception {
        Peer drip = serving(dripping(200, 100));
        Throwable[] seen = new Throwable[1];
        Thread caller = Thread.ofPlatform().start(() -> {
            try {
                BoundedHttp.send(client, get(drip), 1_000_000, Duration.ofSeconds(30));
            } catch (Throwable t) {
                seen[0] = t;
            }
        });
        Thread.sleep(300);
        caller.interrupt();
        caller.join(5000);

        assertThat(seen[0]).isInstanceOf(InterruptedException.class);
        assertThat(drip.gone().await(5, TimeUnit.SECONDS)).as("the connection was closed").isTrue();
    }

    @Test
    void aLimitThatIsNoLimitIsRefusedBeforeAnythingIsSent() throws Exception {
        Peer counting = serving((exchange, sent) -> {
            sent.incrementAndGet();
            exchange.sendResponseHeaders(204, -1);
        });
        HttpRequest request = get(counting);

        assertThatThrownBy(() -> BoundedHttp.send(client, request, 0, SOON)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the largest answer must be positive, was 0");
        assertThatThrownBy(() -> BoundedHttp.sendAsync(client, request, -1, SOON)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BoundedHttp.send(client, request, 10, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the time for the whole answer must be positive, was null");
        assertThatThrownBy(() -> BoundedHttp.send(client, request, 10, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BoundedHttp.sendAsync(client, request, 10, Duration.ofSeconds(-1), StandardCharsets.UTF_8))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(counting.sent().get()).as("what reached the server").isZero();
        assertThat(BoundedHttp.send(client, request, 10, SOON).statusCode()).as("the same server answers when the limits are real").isEqualTo(204);
        assertThat(counting.sent().get()).isEqualTo(1);
    }

    @Test
    void aFaultOfTheConnectionIsTheJdksOwn() throws Exception {
        Peer closed = serving((exchange, sent) -> exchange.sendResponseHeaders(204, -1));
        servers.forEach(server -> server.stop(0));

        assertThatThrownBy(() -> BoundedHttp.send(client, get(closed), 10, Duration.ofSeconds(5))).isInstanceOf(ConnectException.class);
        assertThatThrownBy(() -> BoundedHttp.sendAsync(client, get(closed), 10, Duration.ofSeconds(5)).join())
                .isInstanceOf(CompletionException.class).cause().isInstanceOf(ConnectException.class);
    }
}
