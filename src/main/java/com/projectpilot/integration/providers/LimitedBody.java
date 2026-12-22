package com.projectpilot.integration.providers;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.*;

final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
    private final HttpResponse.BodySubscriber<byte[]> delegate=HttpResponse.BodySubscribers.ofByteArray();
    private Flow.Subscription subscription;
    private long remaining=2*1024*1024;

    public CompletionStage<byte[]> getBody() { return delegate.getBody(); }
    public void onSubscribe(Flow.Subscription subscription) {
        this.subscription=subscription;
        delegate.onSubscribe(subscription);
    }
    public void onNext(List<ByteBuffer> buffers) {
        for(ByteBuffer buffer:buffers) {
            if((remaining-=buffer.remaining())<0) {
                subscription.cancel();
                delegate.onError(new IOException("Provider response exceeded size limit"));
                return;
            }
        }
        delegate.onNext(buffers);
    }
    public void onComplete() { delegate.onComplete(); }
    public void onError(Throwable error) { delegate.onError(error); }
}
