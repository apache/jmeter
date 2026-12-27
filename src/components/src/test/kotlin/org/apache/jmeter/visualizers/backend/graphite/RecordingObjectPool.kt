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

package org.apache.jmeter.visualizers.backend.graphite

import org.apache.commons.pool2.BaseKeyedPooledObjectFactory
import org.apache.commons.pool2.PooledObject
import org.apache.commons.pool2.impl.GenericKeyedObjectPool
import java.io.IOException

/** Records the requested keys and the calls to [close], and fails every attempt to borrow a connection. */
internal class RecordingObjectPool : GenericKeyedObjectPool<SocketConnectionInfos, SocketOutputStream>(
    object : BaseKeyedPooledObjectFactory<SocketConnectionInfos, SocketOutputStream>() {
        override fun create(key: SocketConnectionInfos): SocketOutputStream {
            throw IOException("Simulated connection failure")
        }

        override fun wrap(value: SocketOutputStream): PooledObject<SocketOutputStream> {
            throw UnsupportedOperationException()
        }
    }
) {
    val borrowedKeys = mutableListOf<SocketConnectionInfos>()
    var closeCount = 0

    override fun borrowObject(key: SocketConnectionInfos): SocketOutputStream {
        borrowedKeys.add(key)
        throw IOException("Simulated connection failure")
    }

    override fun close() {
        closeCount++
        super.close()
    }
}
