package com.voltcanary.ingestion.adapter.http;

import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/** Count bytes before forwarding buffers, including responses without Content-Length. */
final class PollingBodySubscriber implements HttpResponse.BodySubscriber<String> {

    static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private final HttpResponse.BodySubscriber<String> body = HttpResponse.BodySubscribers.ofString(
        StandardCharsets.UTF_8
    );
    private Flow.Subscription subscription;
    private int remaining = MAX_RESPONSE_BYTES;
    private boolean rejected;

    @Override
    public CompletionStage<String> getBody() {
        return body.getBody();
    }

    @Override
    public void onSubscribe(Flow.Subscription subscription) {
        this.subscription = subscription;
        body.onSubscribe(subscription);
    }

    @Override
    public void onNext(List<ByteBuffer> buffers) {
        if (rejected) {
            return;
        }
        for (var buffer : buffers) {
            if (buffer.remaining() > remaining) {
                rejected = true;
                body.onError(new AdapterFailure(AdapterFailure.Code.RESPONSE_TOO_LARGE, null));
                subscription.cancel();
                return;
            }
            remaining -= buffer.remaining();
        }
        body.onNext(buffers);
    }

    @Override
    public void onError(Throwable failure) {
        if (!rejected) {
            body.onError(failure);
        }
    }

    @Override
    public void onComplete() {
        if (!rejected) {
            body.onComplete();
        }
    }
}
