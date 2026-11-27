package fr.scopas.tutorials.iso20022;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Reads a pain.001 credit transfer file (any version) and checks what banks reject most often:
 * the number of transactions (NbOfTxs) and the control sum (CtrlSum), in the group header and in each
 * payment information block. Same checks as the free viewer on https://scopas.fr/dev/outil-iso-20022/.
 */
public final class Pain001 {

    public record Transfer(String endToEndId, BigDecimal amount, String currency, String creditor, String iban) {
    }

    public record Report(String messageId, List<Transfer> transfers, List<String> errors) {
        public boolean isValid() {
            return errors.isEmpty();
        }
    }

    private Pain001() {
    }

    /** A DOM parser that refuses DTDs and external entities: payment files come from outside (XXE). */
    static DocumentBuilder safeParser() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder();
    }

    public static Report read(InputStream xml) throws IOException, SAXException, ParserConfigurationException {
        Document doc = safeParser().parse(xml);
        List<String> errors = new ArrayList<>();
        Element groupHeader = first(doc.getDocumentElement(), "GrpHdr");
        if (groupHeader == null) {
            return new Report(null, List.of(), List.of("No GrpHdr: not a pain.001 file"));
        }
        List<Transfer> all = new ArrayList<>();
        for (Element paymentInfo : children(doc.getDocumentElement(), "PmtInf")) {
            List<Transfer> transfers = new ArrayList<>();
            for (Element tx : children(paymentInfo, "CdtTrfTxInf")) {
                Element amount = first(tx, "InstdAmt");
                transfers.add(new Transfer(text(tx, "EndToEndId"),
                        amount == null ? BigDecimal.ZERO : new BigDecimal(amount.getTextContent().trim()),
                        amount == null ? null : amount.getAttribute("Ccy"),
                        text(first(tx, "Cdtr"), "Nm"),
                        text(first(tx, "CdtrAcct"), "IBAN")));
            }
            checkTotals("PmtInf " + text(paymentInfo, "PmtInfId"), paymentInfo, transfers, errors);
            all.addAll(transfers);
        }
        checkTotals("GrpHdr", groupHeader, all, errors);
        return new Report(text(groupHeader, "MsgId"), all, errors);
    }

    private static void checkTotals(String where, Element parent, List<Transfer> transfers, List<String> errors) {
        String count = directText(parent, "NbOfTxs");
        if (count != null && Integer.parseInt(count) != transfers.size()) {
            errors.add(where + ": NbOfTxs is " + count + " but there are " + transfers.size() + " transactions");
        }
        String control = directText(parent, "CtrlSum");
        BigDecimal sum = transfers.stream().map(Transfer::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (control != null && new BigDecimal(control).compareTo(sum) != 0) {
            errors.add(where + ": CtrlSum is " + control + " but the amounts add up to " + sum.toPlainString());
        }
    }

    // DOM helpers, by local name so that every pain.001 version (namespace) works

    private static List<Element> children(Element parent, String localName) {
        List<Element> result = new ArrayList<>();
        NodeList nodes = parent.getElementsByTagNameNS("*", localName);
        for (int i = 0; i < nodes.getLength(); i++) {
            result.add((Element) nodes.item(i));
        }
        return result;
    }

    private static Element first(Element parent, String localName) {
        if (parent == null) {
            return null;
        }
        NodeList nodes = parent.getElementsByTagNameNS("*", localName);
        return nodes.getLength() == 0 ? null : (Element) nodes.item(0);
    }

    private static String text(Element parent, String localName) {
        Element e = first(parent, localName);
        return e == null ? null : e.getTextContent().trim();
    }

    /** Text of a direct child only: PmtInf's own NbOfTxs, not one deeper down. */
    private static String directText(Element parent, String localName) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && localName.equals(e.getLocalName())) {
                return e.getTextContent().trim();
            }
        }
        return null;
    }
}
