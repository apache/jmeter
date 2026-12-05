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

package org.apache.jmeter.protocol.http.parser;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.Collection;
import java.util.Iterator;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.jmeter.protocol.http.util.ConversionUtils;
import org.apache.jorphan.util.StringUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.unbescape.xml.XmlEscape;

/**
 * Collection class designed for handling URLs
 * <p>
 * Before a URL is added to the collection, it is wrapped in a URLString class.
 * The iterator unwraps the URL before return.
 * <p>
 * N.B. Designed for use by HTMLParser, so is not a full implementation - e.g.
 * does not support remove()
 */
public class URLCollection implements Iterable<URL> {
    private static final Logger log = LoggerFactory.getLogger(URLCollection.class);
    /** Scheme at the start of an absolute URL, as defined in RFC 3986 */
    private static final Pattern URL_SCHEME = Pattern.compile("([a-zA-Z][a-zA-Z0-9+.-]*):"); // $NON-NLS-1$
    private final Collection<URLString> coll;

    /**
     * Creates a new URLCollection from an existing Collection
     *
     * @param c collection to start with (Must not be {@code null})
     */
    public URLCollection(Collection<URLString> c) {
        coll = Objects.requireNonNull(c, "collection must not be null");
    }

    /**
     * Adds the URL to the Collection, first wrapping it in the URLString class
     *
     * @param u
     *            URL to add
     * @return boolean condition returned by the add() method of the underlying
     *         collection
     */
    public boolean add(URL u) {
        return coll.add(new URLString(u));
    }

    /**
     * Convenience method for adding URLs to the collection. If the url
     * parameter is <code>null</code>, empty or URL is malformed, nothing is
     * done
     *
     * @param url
     *            String, may be null or empty
     * @param baseUrl
     *            base for <code>url</code> to add information, which might be
     *            missing in <code>url</code>
     * @return boolean condition returned by the add() method of the underlying
     *         collection
     */
    public boolean addURL(String url, URL baseUrl) {
        if (StringUtilities.isEmpty(url)) {
            return false;
        }
        url=XmlEscape.unescapeXml(url);
        url = replaceBackslashesInPath(url, baseUrl);
        boolean b;
        try {
            b = this.add(ConversionUtils.makeRelativeURL(baseUrl, url));
        } catch (MalformedURLException mfue) {
            // No WARN message to avoid performance impact
            if(log.isDebugEnabled()) {
                log.debug("Error occurred building relative url for: {}, message: {}", url, mfue.getMessage());
            }
            // No point in adding the URL as String as it will result in null
            // returned during iteration, see URLString
            // See https://bz.apache.org/bugzilla/show_bug.cgi?id=55092
            return false;
        }
        return b;
    }

    /**
     * Browsers treat {@code \} as {@code /} in the path of http(s) URLs
     * (see the <a href="https://url.spec.whatwg.org/">WHATWG URL Standard</a>),
     * so pages that use backslashes still load their resources.
     * Do the same, otherwise the backslash gets percent-encoded to {@code %5C}
     * and the resource cannot be downloaded.
     * The query string and the fragment are left unchanged.
     *
     * @param url     the URL as found in the page, possibly relative
     * @param baseUrl the URL used to resolve a relative {@code url}, may be {@code null}
     * @return {@code url} with backslashes in its path replaced by slashes
     * @see <a href="https://github.com/apache/jmeter/issues/6433">Issue 6433</a>
     */
    private static String replaceBackslashesInPath(String url, URL baseUrl) {
        int firstBackslash = url.indexOf('\\');
        if (firstBackslash < 0) {
            return url;
        }
        int pathEnd = url.length();
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '?' || c == '#') {
                pathEnd = i;
                break;
            }
        }
        if (firstBackslash >= pathEnd) {
            return url;
        }
        Matcher scheme = URL_SCHEME.matcher(url);
        String protocol;
        if (scheme.lookingAt()) {
            protocol = scheme.group(1);
        } else if (baseUrl != null) {
            protocol = baseUrl.getProtocol();
        } else {
            return url;
        }
        if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) { // $NON-NLS-1$ $NON-NLS-2$
            return url;
        }
        return url.substring(0, pathEnd).replace('\\', '/') + url.substring(pathEnd);
    }

    @Override
    public Iterator<URL> iterator() {
        return new UrlIterator(coll.iterator());
    }

    /**
     * Private iterator used to unwrap the URL from the URLString class
     */
    private static class UrlIterator implements Iterator<URL> {
        private final Iterator<? extends URLString> iter;

        UrlIterator(Iterator<? extends URLString> i) {
            iter = i;
        }

        @Override
        public boolean hasNext() {
            return iter.hasNext();
        }

        /**
         * Unwraps the URLString class to return the URL
         */
        @Override
        public URL next() {
            return iter.next().getURL();
        }

        @Override
        public void remove() {
            throw new UnsupportedOperationException();
        }
    }
}
