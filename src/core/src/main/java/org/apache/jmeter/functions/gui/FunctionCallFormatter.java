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

package org.apache.jmeter.functions.gui;

import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.testelement.property.PropertyIterator;

/**
 * Formats JMeter function call strings without initializing Swing/AWT classes.
 */
final class FunctionCallFormatter {
    private static final char ANY_NORMAL_CHAR = ' ';

    private FunctionCallFormatter() {
    }

    static String buildFunctionCallString(String functionName, Arguments args) {
        StringBuilder functionCall = new StringBuilder("${");
        functionCall.append(functionName);
        if (!args.getArguments().isEmpty()) {
            functionCall.append("(");
            PropertyIterator iter = args.iterator();
            boolean first = true;
            while (iter.hasNext()) {
                Argument arg = (Argument) iter.next().getObjectValue();
                if (!first) {
                    functionCall.append(",");
                }
                functionCall.append(escapeCommata(arg.getValue()));
                first = false;
            }
            functionCall.append(")");
        }
        functionCall.append("}");
        return functionCall.toString();
    }

    /**
     * Puts a backslash before each comma that is outside <code>${...}</code> and is not escaped yet.
     */
    private static String escapeCommata(String arg) {
        int level = 0;
        StringBuilder result = new StringBuilder(arg.length());
        char lastChar = ANY_NORMAL_CHAR;
        for (int i = 0; i < arg.length(); i++) {
            char nextChar = arg.charAt(i);
            if (lastChar == '\\') {
                lastChar = ANY_NORMAL_CHAR;
            } else if (lastChar == '$' && nextChar == '{') {
                level++;
                lastChar = ANY_NORMAL_CHAR;
            } else if (nextChar == '}') {
                level--;
                lastChar = ANY_NORMAL_CHAR;
            } else if (nextChar == ',' && level == 0) {
                result.append('\\');
                lastChar = ANY_NORMAL_CHAR;
            } else {
                lastChar = nextChar;
            }
            result.append(nextChar);
        }
        return result.toString();
    }
}
