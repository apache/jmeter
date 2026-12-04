/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to you under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.jmeter.protocol.http.sampler;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.hc.client5.http.async.AsyncExecCallback;
import org.apache.hc.client5.http.async.AsyncExecChainHandler;
import org.apache.hc.client5.http.impl.async.HttpAsyncClientBuilder;
import org.apache.hc.core5.http.EntityDetails;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.nio.AsyncDataConsumer;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * HttpClient hands over the response before it returns the connection to the pool.
 * Wait for that, so the next sample can reuse it.
 */
final class AsyncConnectionRelease {
    private static final Logger log = LoggerFactory.getLogger(AsyncConnectionRelease.class);

    private static final String CONTEXT_ATTRIBUTE = "__jmeter.CONNECTION_RELEASE__"; //$NON-NLS-1$

    private static final long MAX_WAIT_MILLIS = 1000;

    private static final AsyncExecChainHandler TRACK_RELEASE = (request, entityProducer, scope, chain, callback) -> {
        AsyncConnectionRelease release =
                (AsyncConnectionRelease) scope.clientContext.getAttribute(CONTEXT_ATTRIBUTE);
        chain.proceed(request, entityProducer, scope,
                release == null ? callback : release.new ReleaseTrackingCallback(callback));
    };

    private final CountDownLatch released = new CountDownLatch(1);

    static void install(HttpAsyncClientBuilder builder) {
        builder.addExecInterceptorFirst("jmeter-connection-release", TRACK_RELEASE);
    }

    static void attach(HttpContext context) {
        context.setAttribute(CONTEXT_ATTRIBUTE, new AsyncConnectionRelease());
    }

    /** Does nothing for a context without {@link #attach}, as used for HTTP/1.1. */
    static void await(HttpContext context) {
        AsyncConnectionRelease release = (AsyncConnectionRelease) context.getAttribute(CONTEXT_ATTRIBUTE);
        if (release == null) {
            return;
        }
        try {
            if (!release.released.await(MAX_WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
                log.debug("HTTP/2 connection release callback did not arrive within {} ms", MAX_WAIT_MILLIS);
            }
        } catch (InterruptedException e) {
            // The response is complete, so the sample keeps it
            Thread.currentThread().interrupt();
        }
    }

    private final class ReleaseTrackingCallback implements AsyncExecCallback {
        private final AsyncExecCallback delegate;

        private ReleaseTrackingCallback(AsyncExecCallback delegate) {
            this.delegate = delegate;
        }

        @Override
        public AsyncDataConsumer handleResponse(HttpResponse response, EntityDetails entityDetails)
                throws HttpException, IOException {
            return delegate.handleResponse(response, entityDetails);
        }

        @Override
        public void handleInformationResponse(HttpResponse response) throws HttpException, IOException {
            delegate.handleInformationResponse(response);
        }

        @Override
        public void completed() {
            try {
                delegate.completed();
            } finally {
                released.countDown();
            }
        }

        @Override
        public void failed(Exception cause) {
            try {
                delegate.failed(cause);
            } finally {
                released.countDown();
            }
        }
    }
}
