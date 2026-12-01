package fr.scopas.tutorials.einvoice;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

/**
 * Reads an electronic invoice, in UBL (Invoice, CreditNote) or CII (the XML inside a Factur-X PDF), and checks
 * the main EN 16931 rules on required data, totals and VAT, plus the SIREN check digit. It is neither an XSD nor
 * a full Schematron validation: an invoice without errors here can still be rejected.
 * A smaller set of the checks made by the free tool on https://scopas.fr/dev/outil-facture-electronique/.
 */
public final class EInvoice {

    public record Party(String name, String country, String siren) {
    }

    public record Line(String id, String name, BigDecimal net) {
    }

    public record Vat(String category, BigDecimal rate, BigDecimal base, BigDecimal amount) {
    }

    /** A document level allowance (reduces the total) or charge (increases it). */
    public record Adjustment(boolean charge, BigDecimal amount) {
    }

    /** Amounts are null when the file doesn't give them. */
    public record Totals(BigDecimal lines, BigDecimal allowances, BigDecimal charges, BigDecimal net, BigDecimal vat,
                         BigDecimal gross, BigDecimal prepaid, BigDecimal rounding, BigDecimal payable) {
    }

    /** Both syntaxes are read into this model. */
    public record Invoice(String syntax, String number, String date, String type, String currency, Party seller,
                          Party buyer, List<Line> lines, List<Adjustment> adjustments, List<Vat> vat, Totals totals) {
    }

    public record Report(Invoice invoice, List<String> errors) {
        public boolean isValid() {
            return errors.isEmpty();
        }
    }

    private static final String UBL = "urn:oasis:names:specification:ubl:schema:xsd:";
    private static final String CII = "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:";
    private static final BigDecimal HALF_CENT = new BigDecimal("0.005");

    private EInvoice() {
    }

    /** A DOM parser that refuses DTDs and external entities: invoices come from outside (XXE). */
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

    /**
     * @throws IllegalArgumentException if the file is neither UBL nor CII, or if an amount isn't a decimal number
     */
    public static Report read(InputStream xml) throws IOException, SAXException, ParserConfigurationException {
        Document doc = safeParser().parse(xml);
        Element root = doc.getDocumentElement();
        String name = root.getLocalName();
        String namespace = String.valueOf(root.getNamespaceURI());
        Invoice invoice;
        if ((name.equals("Invoice") || name.equals("CreditNote")) && namespace.equals(UBL + name + "-2")) {
            invoice = readUbl(root, name.equals("CreditNote"));
        } else if (name.equals("CrossIndustryInvoice") && namespace.startsWith(CII)) {
            invoice = readCii(root);
        } else {
            throw new IllegalArgumentException("Neither a UBL nor a CII invoice: " + name);
        }
        return new Report(invoice, check(invoice));
    }

    private static Invoice readUbl(Element root, boolean credit) {
        String currency = text(root, "DocumentCurrencyCode");
        Element totals = at(root, "LegalMonetaryTotal");
        // A second TaxTotal may give the VAT in the accounting currency
        Element tax = children(root, "TaxTotal").stream()
                .filter(t -> at(t, "TaxAmount") != null && currency.equals(at(t, "TaxAmount").getAttribute("currencyID")))
                .findFirst().orElse(null);
        return new Invoice("UBL", text(root, "ID"), text(root, "IssueDate"),
                text(root, credit ? "CreditNoteTypeCode" : "InvoiceTypeCode"), currency,
                ublParty(at(root, "AccountingSupplierParty/Party")),
                ublParty(at(root, "AccountingCustomerParty/Party")),
                children(root, credit ? "CreditNoteLine" : "InvoiceLine").stream()
                        .map(l -> new Line(text(l, "ID"), text(l, "Item/Name"), amount(l, "LineExtensionAmount")))
                        .toList(),
                children(root, "AllowanceCharge").stream()
                        .map(a -> new Adjustment(isTrue(text(a, "ChargeIndicator")), amount(a, "Amount")))
                        .toList(),
                children(tax, "TaxSubtotal").stream()
                        .map(s -> new Vat(text(s, "TaxCategory/ID"), amount(s, "TaxCategory/Percent"),
                                amount(s, "TaxableAmount"), amount(s, "TaxAmount")))
                        .toList(),
                new Totals(amount(totals, "LineExtensionAmount"), amount(totals, "AllowanceTotalAmount"),
                        amount(totals, "ChargeTotalAmount"), amount(totals, "TaxExclusiveAmount"),
                        amount(tax, "TaxAmount"), amount(totals, "TaxInclusiveAmount"),
                        amount(totals, "PrepaidAmount"), amount(totals, "PayableRoundingAmount"),
                        amount(totals, "PayableAmount")));
    }

    private static Party ublParty(Element party) {
        return new Party(text(party, "PartyLegalEntity/RegistrationName"),
                text(party, "PostalAddress/Country/IdentificationCode"),
                siren(at(party, "PartyLegalEntity/CompanyID")));
    }

    private static Invoice readCii(Element root) {
        Element doc = at(root, "ExchangedDocument");
        Element trade = at(root, "SupplyChainTradeTransaction");
        Element settlement = at(trade, "ApplicableHeaderTradeSettlement");
        Element totals = at(settlement, "SpecifiedTradeSettlementHeaderMonetarySummation");
        String currency = text(settlement, "InvoiceCurrencyCode");
        // The VAT total may be repeated in the accounting currency
        List<Element> vatTotals = children(totals, "TaxTotalAmount");
        Element vat = vatTotals.stream().filter(v -> currency.equals(v.getAttribute("currencyID"))).findFirst()
                .orElse(vatTotals.size() == 1 && !vatTotals.getFirst().hasAttribute("currencyID")
                        ? vatTotals.getFirst() : null);
        return new Invoice("CII", text(doc, "ID"), text(doc, "IssueDateTime/DateTimeString"), text(doc, "TypeCode"),
                currency,
                ciiParty(at(trade, "ApplicableHeaderTradeAgreement/SellerTradeParty")),
                ciiParty(at(trade, "ApplicableHeaderTradeAgreement/BuyerTradeParty")),
                children(trade, "IncludedSupplyChainTradeLineItem").stream()
                        .map(l -> new Line(text(l, "AssociatedDocumentLineDocument/LineID"),
                                text(l, "SpecifiedTradeProduct/Name"),
                                amount(l, "SpecifiedLineTradeSettlement/"
                                        + "SpecifiedTradeSettlementLineMonetarySummation/LineTotalAmount")))
                        .toList(),
                children(settlement, "SpecifiedTradeAllowanceCharge").stream()
                        .map(a -> new Adjustment(isTrue(text(a, "ChargeIndicator/Indicator")),
                                amount(a, "ActualAmount")))
                        .toList(),
                children(settlement, "ApplicableTradeTax").stream()
                        .map(t -> new Vat(text(t, "CategoryCode"), amount(t, "RateApplicablePercent"),
                                amount(t, "BasisAmount"), amount(t, "CalculatedAmount")))
                        .toList(),
                new Totals(amount(totals, "LineTotalAmount"), amount(totals, "AllowanceTotalAmount"),
                        amount(totals, "ChargeTotalAmount"), amount(totals, "TaxBasisTotalAmount"),
                        amount(vat, ""), amount(totals, "GrandTotalAmount"), amount(totals, "TotalPrepaidAmount"),
                        amount(totals, "RoundingAmount"), amount(totals, "DuePayableAmount")));
    }

    private static Party ciiParty(Element party) {
        return new Party(text(party, "Name"), text(party, "PostalTradeAddress/CountryID"),
                siren(at(party, "SpecifiedLegalOrganization/ID")));
    }

    private static List<String> check(Invoice invoice) {
        List<String> errors = new ArrayList<>();
        Totals t = invoice.totals();
        require("BR-02", "invoice number", invoice.number(), errors);
        require("BR-03", "issue date", invoice.date(), errors);
        require("BR-04", "document type", invoice.type(), errors);
        require("BR-05", "currency", invoice.currency(), errors);
        require("BR-06", "seller name", invoice.seller().name(), errors);
        require("BR-07", "buyer name", invoice.buyer().name(), errors);
        require("BR-09", "seller country", invoice.seller().country(), errors);
        require("BR-11", "buyer country", invoice.buyer().country(), errors);
        require("BR-12", "sum of the lines", t.lines(), errors);
        require("BR-13", "total without VAT", t.net(), errors);
        require("BR-14", "total with VAT", t.gross(), errors);
        require("BR-15", "amount due", t.payable(), errors);
        require("BR-CO-15", "VAT total in the invoice currency", t.vat(), errors);
        if (invoice.lines().isEmpty()) {
            errors.add("BR-16: no invoice line");
        }
        if (invoice.vat().isEmpty()) {
            errors.add("BR-CO-18: no VAT breakdown");
        }
        for (Line line : invoice.lines()) {
            require("BR-24", "net amount of line " + line.id(), line.net(), errors);
        }

        if (!invoice.lines().isEmpty()) {
            same("BR-CO-10: sum of the lines", t.lines(), total(invoice.lines(), Line::net), errors);
        }
        checkAdjustments("BR-CO-11", "allowances", false, t.allowances(), invoice, errors);
        checkAdjustments("BR-CO-12", "charges", true, t.charges(), invoice, errors);
        if (t.lines() != null) {
            same("BR-CO-13: total without VAT", t.net(),
                    t.lines().add(orZero(t.charges())).subtract(orZero(t.allowances())), errors);
        }
        if (!invoice.vat().isEmpty()) {
            same("BR-CO-14: VAT total", t.vat(), total(invoice.vat(), Vat::amount), errors);
        }
        if (t.net() != null && t.vat() != null) {
            same("BR-CO-15: total with VAT", t.gross(), t.net().add(t.vat()), errors);
        }
        if (t.gross() != null) {
            same("BR-CO-16: amount due", t.payable(),
                    t.gross().subtract(orZero(t.prepaid())).add(orZero(t.rounding())), errors);
        }
        invoice.vat().forEach(v -> checkVat(v, errors));

        checkSiren("seller", invoice.seller(), errors);
        checkSiren("buyer", invoice.buyer(), errors);
        return errors;
    }

    private static void checkAdjustments(String rule, String label, boolean charge, BigDecimal given,
                                         Invoice invoice, List<String> errors) {
        List<Adjustment> items = invoice.adjustments().stream().filter(a -> a.charge() == charge).toList();
        if (given == null && !items.isEmpty()) {
            errors.add(rule + ": missing total of the " + label);
        }
        same(rule + ": sum of the " + label, given, total(items, Adjustment::amount), errors);
    }

    /** BR-CO-17: the official rule allows a difference of less than one currency unit. */
    private static void checkVat(Vat vat, List<String> errors) {
        require("BR-45", "VAT taxable amount", vat.base(), errors);
        require("BR-46", "VAT amount", vat.amount(), errors);
        if (vat.base() == null || vat.amount() == null) {
            return;
        }
        BigDecimal rate = orZero(vat.rate());
        BigDecimal expected = cents(vat.base().abs().multiply(rate).movePointLeft(2));
        BigDecimal gap = vat.amount().abs().subtract(expected).abs();
        boolean zeroRateWithVat = rate.signum() == 0 && vat.amount().signum() != 0;
        if (gap.compareTo(BigDecimal.ONE) >= 0 || zeroRateWithVat) {
            errors.add("BR-CO-17: VAT " + vat.category() + " " + rate.toPlainString() + "% is "
                    + vat.amount().toPlainString() + " but base x rate gives " + expected.toPlainString());
        }
    }

    private static void checkSiren(String who, Party party, List<String> errors) {
        if (!party.siren().isEmpty() && !isSiren(party.siren())) {
            errors.add("Invalid " + who + " SIREN: " + party.siren());
        }
    }

    /** Nine digits with a Luhn check digit. This doesn't prove that the company exists. */
    public static boolean isSiren(String value) {
        if (!value.matches("[0-9]{9}")) {
            return false;
        }
        int sum = 0;
        for (int i = 0; i < 9; i++) {
            int digit = (value.charAt(8 - i) - '0') * (i % 2 == 0 ? 1 : 2);
            sum += digit > 9 ? digit - 9 : digit;
        }
        return sum % 10 == 0;
    }

    /** To the cent, halves up towards plus infinity, like round() in the official XPath rules: -0.125 gives -0.12. */
    static BigDecimal cents(BigDecimal value) {
        return value.add(HALF_CENT).setScale(2, RoundingMode.FLOOR);
    }

    private static void require(String rule, String label, Object value, List<String> errors) {
        if (value == null || value.equals("")) {
            errors.add(rule + ": missing " + label);
        }
    }

    /** compareTo, not equals: 1380.0 and 1380.00 are the same amount. */
    private static void same(String label, BigDecimal given, BigDecimal expected, List<String> errors) {
        BigDecimal rounded = cents(expected);
        if (given != null && given.compareTo(rounded) != 0) {
            errors.add(label + " is " + given.toPlainString() + " but should be " + rounded.toPlainString());
        }
    }

    private static <T> BigDecimal total(List<T> items, Function<T, BigDecimal> amount) {
        return items.stream().map(amount.andThen(EInvoice::orZero)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static boolean isTrue(String value) {
        return value.equals("true") || value.equals("1");
    }

    // DOM helpers: direct children by local name, whatever the namespace prefix

    private static List<Element> children(Element parent, String localName) {
        List<Element> result = new ArrayList<>();
        for (Node n = parent == null ? null : parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && localName.equals(e.getLocalName())) {
                result.add(e);
            }
        }
        return result;
    }

    private static Element at(Element parent, String path) {
        Element current = parent;
        if (!path.isEmpty()) {
            for (String name : path.split("/")) {
                List<Element> found = children(current, name);
                current = found.isEmpty() ? null : found.getFirst();
            }
        }
        return current;
    }

    private static String text(Element parent, String path) {
        Element e = at(parent, path);
        return e == null ? "" : e.getTextContent().trim();
    }

    /** XML decimals have no exponent: "1E3" is refused, although BigDecimal would accept it. */
    private static BigDecimal amount(Element parent, String path) {
        String value = text(parent, path);
        if (value.isEmpty()) {
            return null;
        }
        if (!value.matches("[+-]?([0-9]+(\\.[0-9]*)?|\\.[0-9]+)")) {
            throw new IllegalArgumentException("Not a decimal number: " + value);
        }
        return new BigDecimal(value);
    }

    /** A SIREN is an identifier with the scheme code 0002. */
    private static String siren(Element id) {
        return id != null && "0002".equals(id.getAttribute("schemeID")) ? id.getTextContent().trim() : "";
    }
}
