package com.tsdlanm.documentreader.util;

import java.io.InputStream;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/** Creates namespace-aware pull parsers. Lets the parsers run on Android and in JVM unit tests. */
public interface XmlFactory {
    default InputStream limitXml(InputStream in) {
        return in;
    }

    default boolean cancelled() {
        return false;
    }

    XmlPullParser newParser() throws XmlPullParserException;
}
