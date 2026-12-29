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

package org.apache.jmeter.protocol.tcp.sampler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

import org.apache.jmeter.samplers.SampleResult;
import org.junit.jupiter.api.Test;

public class LengthPrefixedBinaryTCPClientImplTest {

    @Test
    public void testError() throws Exception {
        ByteArrayOutputStream os = null;
        ByteArrayInputStream is = null;
        LengthPrefixedBinaryTCPClientImpl lp = new LengthPrefixedBinaryTCPClientImpl();
        try {
            lp.write(os, is);
            fail("Expected java.lang.UnsupportedOperationException");
        } catch (java.lang.UnsupportedOperationException expected) {
        }
    }

    @Test
    public void testValid() throws Exception {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        LengthPrefixedBinaryTCPClientImpl lp = new LengthPrefixedBinaryTCPClientImpl();
        final String DATA = "31323334353637";
        lp.write(os, DATA);
        os.close();
        final byte[] byteArray = os.toByteArray();
        assertEquals(2+DATA.length()/2, byteArray.length);
        ByteArrayInputStream is = new ByteArrayInputStream(byteArray);
        assertEquals(DATA, lp.read(is, new SampleResult()));
    }

    @Test
    public void readsPrefixAndMessageThatArriveInPieces() throws Exception {
        InputStream is = oneByteAtATime(0, 3, 0x41, 0x42, 0x43);

        assertEquals("414243", new LengthPrefixedBinaryTCPClientImpl().read(is, new SampleResult()));
    }

    @Test
    public void returnsEmptyResponseWhenConnectionClosesBeforePrefix() throws Exception {
        assertEquals("", new LengthPrefixedBinaryTCPClientImpl().read(oneByteAtATime(), new SampleResult()));
    }

    @Test
    public void failsWhenConnectionClosesInsidePrefix() {
        ReadException e = assertThrows(ReadException.class,
                () -> new LengthPrefixedBinaryTCPClientImpl().read(oneByteAtATime(0), new SampleResult()));

        assertEquals("00", e.getPartialResponse());
    }

    @Test
    public void failsWhenConnectionClosesInsideMessage() {
        ReadException e = assertThrows(ReadException.class,
                () -> new LengthPrefixedBinaryTCPClientImpl().read(oneByteAtATime(0, 3, 0x41), new SampleResult()));

        assertEquals("41", e.getPartialResponse());
    }

    private static InputStream oneByteAtATime(int... bytes) {
        byte[] data = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            data[i] = (byte) bytes[i];
        }
        return new ByteArrayInputStream(data) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(len, 1));
            }
        };
    }
}
