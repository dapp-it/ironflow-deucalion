// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.nio.charset.Charset;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The answer of another machine, read with a limit on its size and a limit on the time the WHOLE answer may take: the one door through
 * which the product reads text from an HTTP peer.
 *
 * <p>A plain {@code BodyHandlers.ofString()} keeps every byte the peer sends, so whoever answers decides how much memory this process
 * spends. {@link HttpRequest#timeout} does not stop that either: it ends with the response HEADERS, so a peer that sends the headers and
 * then a byte a minute holds the caller for as long as it likes. Both limits are therefore arguments with no default: a call site names
 * the largest answer it can use and the longest it will wait for all of it, and cannot forget either.
 *
 * <p>The size is the JDK's own ({@link BodyHandlers#limiting}): the subscription is cancelled when the limit is passed, so the bytes behind
 * it are never read; the failure is a {@link TooLarge}. The time is a deadline on the whole exchange, connect to last byte: when it is
 * reached the exchange is cancelled (the connection is closed) and the failure is an {@link HttpTimeoutException}. Both are
 * {@link IOException}s, which is what the callers of {@link HttpClient#send} already catch.
 *
 * <p>{@link #send} blocks for a caller that blocks; {@link #sendAsync} is the same without a thread waiting, for a caller that is reactive
 * ({@code Mono.fromFuture}); cancelling the future cancels the exchange. A failure of the future is its usual {@link CompletionException}
 * around the {@link IOException}.
 */
public final class BoundedHttp {

    private BoundedHttp() {
    }

    /** The peer sent more than the caller can use; what was read is dropped. */
    public static final class TooLarge extends IOException {

        private static final long serialVersionUID = 1L;

        TooLarge(int most, Throwable cause) {
            super("the answer is larger than " + most + " bytes", cause);
        }
    }

    /** {@link #send(HttpClient, HttpRequest, int, Duration, Charset)} with the character set the answer names, else UTF-8 ({@code ofString()}). */
    public static HttpResponse<String> send(HttpClient client, HttpRequest request, int mostBytes, Duration whole)
            throws IOException, InterruptedException {
        return await(start(client, request, mostBytes, whole, null));
    }

    /**
     * Sends {@code request} and reads at most {@code mostBytes} of the answer, all of it within {@code whole}.
     *
     * @throws TooLarge when the answer is longer than {@code mostBytes}
     * @throws HttpTimeoutException when the whole answer has not arrived after {@code whole}
     * @throws IllegalArgumentException when a limit is not positive: nothing is sent
     */
    public static HttpResponse<String> send(HttpClient client, HttpRequest request, int mostBytes, Duration whole, Charset charset)
            throws IOException, InterruptedException {
        return await(start(client, request, mostBytes, whole, Objects.requireNonNull(charset, "charset")));
    }

    /** {@link #send(HttpClient, HttpRequest, int, Duration)} without a waiting thread. */
    public static CompletableFuture<HttpResponse<String>> sendAsync(HttpClient client, HttpRequest request, int mostBytes, Duration whole) {
        return start(client, request, mostBytes, whole, null);
    }

    /** {@link #send(HttpClient, HttpRequest, int, Duration, Charset)} without a waiting thread. */
    public static CompletableFuture<HttpResponse<String>> sendAsync(HttpClient client, HttpRequest request, int mostBytes, Duration whole,
            Charset charset) {
        return start(client, request, mostBytes, whole, Objects.requireNonNull(charset, "charset"));
    }

    private static CompletableFuture<HttpResponse<String>> start(HttpClient client, HttpRequest request, int mostBytes, Duration whole,
            Charset charset) {
        if (mostBytes <= 0) {
            throw new IllegalArgumentException("the largest answer must be positive, was " + mostBytes);
        }
        if (whole == null || whole.isZero() || whole.isNegative()) {
            throw new IllegalArgumentException("the time for the whole answer must be positive, was " + whole);
        }
        CompletableFuture<HttpResponse<String>> call = client.sendAsync(request,
                BodyHandlers.limiting(charset == null ? BodyHandlers.ofString() : BodyHandlers.ofString(charset), mostBytes));
        // Cancelling what the caller holds cancels the exchange: the connection is closed and no byte more is read.
        CompletableFuture<HttpResponse<String>> answer = new CompletableFuture<>() {
            @Override
            public boolean cancel(boolean mayInterruptIfRunning) {
                call.cancel(true);
                return super.cancel(mayInterruptIfRunning);
            }
        };
        // The clock holds no answer: it is finished the moment the exchange is, and its timer goes with it.
        CompletableFuture<Void> deadline = new CompletableFuture<Void>().orTimeout(whole.toNanos(), TimeUnit.NANOSECONDS);
        call.whenComplete((response, fault) -> {
            deadline.complete(null);
            if (fault == null) {
                answer.complete(response);
            } else {
                answer.completeExceptionally(failure(fault, mostBytes));
            }
        });
        deadline.whenComplete((done, late) -> {
            if (late instanceof TimeoutException) {
                answer.completeExceptionally(new HttpTimeoutException("no complete answer within " + whole));
                call.cancel(true);
            }
        });
        return answer;
    }

    private static HttpResponse<String> await(CompletableFuture<HttpResponse<String>> answer) throws IOException, InterruptedException {
        try {
            return answer.get();
        } catch (InterruptedException e) {
            answer.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof RuntimeException run) {
                throw run;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IOException(cause);
        }
    }

    /** What the JDK says once the limit is passed is an IOException about the "capacity"; the caller learns it as a {@link TooLarge}. */
    private static Throwable failure(Throwable fault, int mostBytes) {
        Throwable cause = fault instanceof CompletionException && fault.getCause() != null ? fault.getCause() : fault;
        if (cause instanceof IOException io && io.getMessage() != null && io.getMessage().startsWith("body exceeds capacity")) {
            return new TooLarge(mostBytes, io);
        }
        return cause;
    }
}
