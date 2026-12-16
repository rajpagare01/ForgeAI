package com.forgeai.testing.infrastructure.parser;

import org.w3c.dom.Document;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SecureXmlParserHelper {

    private static final Pattern REQ_PATTERN = Pattern.compile("REQ-\\d+", Pattern.CASE_INSENSITIVE);

    private SecureXmlParserHelper() {}

    public static Document parseXmlSecurely(byte[] xmlBytes) throws Exception {
        if (xmlBytes == null || xmlBytes.length == 0) {
            throw new IllegalArgumentException("XML payload must not be empty");
        }
        return parseXmlSecurely(new ByteArrayInputStream(xmlBytes));
    }

    public static Document parseXmlSecurely(InputStream inputStream) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        try {
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        } catch (ParserConfigurationException ignored) {
            // Ignored on parsers without this feature
        }
        try {
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        } catch (IllegalArgumentException ignored) {
            // Ignored on parsers without JAXP 1.5 attributes
        }
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);

        DocumentBuilder builder = factory.newDocumentBuilder();
        Document doc = builder.parse(inputStream);
        doc.getDocumentElement().normalize();
        return doc;
    }

    public static String extractRequirementKey(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher matcher = REQ_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group().toUpperCase();
        }
        return null;
    }
}
