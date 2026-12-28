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

package org.apache.jmeter.test

import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Creates an implementation of the interface [T] that passes every call to [handler], `toString`, `equals`, and
 * `hashCode` included. The argument array is empty for a method without parameters.
 */
inline fun <reified T : Any> proxy(
    crossinline handler: (Method, Array<Any?>) -> Any?
): T = Proxy.newProxyInstance(
    T::class.java.classLoader,
    arrayOf(T::class.java)
) { _, method, args ->
    handler(method, args ?: emptyArray())
} as T
