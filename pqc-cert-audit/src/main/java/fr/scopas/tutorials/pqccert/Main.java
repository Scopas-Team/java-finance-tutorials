package fr.scopas.tutorials.pqccert;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.io.IOException;
import java.security.cert.Certificate;
import java.security.cert.CertificateEncodingException;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

/**
 * Command line: {@code pqc-cert-audit file.pem [more.pem|cert.der ...]}, or {@code pqc-cert-audit --host example.com[:443]}
 * to audit the chain a TLS server actually presents. Prints one line per certificate and its
 * findings; exits with 1 if any certificate has an error (expired, short RSA key, SHA-1), 2 if one is
 * quantum-vulnerable and valid after 2030.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            System.err.println("Usage: pqc-cert-audit file.pem [more files] | --host example.com[:443]");
            System.exit(64);
        }
        int status = 0;
        LocalDate today = LocalDate.now();
        List<String> inputs = args[0].equals("--host") && args.length == 2 ? List.of(args[1]) : List.of(args);
        boolean host = args[0].equals("--host");
        for (String file : inputs) {
            byte[] bytes = host ? serverChain(file) : Files.readAllBytes(Path.of(file));
            CertificateAudit.Report r = CertificateAudit.analyse(bytes, today);
            for (CertificateAudit.Cert c : r.certs()) {
                System.out.printf("%s | %s | %s | until %s | %s%n", c.subject(), c.keyAlg(), c.sigAlg(), c.notAfter(), c.quantum());
                for (CertificateAudit.Finding f : c.findings()) {
                    System.out.println("    " + f.severity() + " " + f.code() + " " + f.args());
                    if (f.severity() == CertificateAudit.Severity.ERROR) {
                        status = 1;
                    } else if (status == 0 && (f.code().equals("after-2030") || f.code().equals("after-2035"))) {
                        status = 2;
                    }
                }
            }
            for (int n : r.unreadable()) {
                System.out.println(file + ": block " + n + " is not a readable certificate");
                status = 1;
            }
        }
        System.exit(status);
    }

    /**
     * Connects to a TLS server and returns the certificates it presents (leaf first), as PEM text. The
     * chain must be trusted by the JDK; the key exchange chosen is printed too.
     */
    static byte[] serverChain(String hostPort) throws IOException {
        String host = hostPort.replaceFirst(":\\d+$", "");
        int port = hostPort.matches(".*:\\d+") ? Integer.parseInt(hostPort.substring(hostPort.lastIndexOf(':') + 1)) : 443;
        try (SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket(host, port)) {
            SSLParameters p = socket.getSSLParameters();
            p.setServerNames(List.of(new SNIHostName(host)));
            socket.setSSLParameters(p);
            socket.setSoTimeout(15_000);
            socket.startHandshake();
            System.out.println(host + ":" + port + " | " + socket.getSession().getProtocol() + " | " + socket.getSession().getCipherSuite());
            StringBuilder pem = new StringBuilder();
            for (Certificate c : socket.getSession().getPeerCertificates()) {
                pem.append("-----BEGIN CERTIFICATE-----\n").append(Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(c.getEncoded())).append("\n-----END CERTIFICATE-----\n");
            }
            return pem.toString().getBytes(StandardCharsets.US_ASCII);
        } catch (CertificateEncodingException e) {
            throw new IOException(e);
        }
    }
}
