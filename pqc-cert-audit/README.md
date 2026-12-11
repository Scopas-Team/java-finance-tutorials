# pqc-cert-audit: which certificates would a quantum computer break?

Reads X.509 certificates (PEM, one or many, or DER) and reports, for each one:

- whether its key is **quantum-vulnerable** (RSA, elliptic curves, EdDSA, DSA, DH: broken by Shor's algorithm)
  or **post-quantum** (ML-DSA, SLH-DSA, ML-KEM, LMS, XMSS);
- classical weaknesses: RSA under 2,048 bits, SHA-1 or MD5 signatures, expiry;
- the deadlines that apply: end 2030 for critical systems and 2035 for as complete a migration as possible
  (EU coordinated roadmap), RSA of 3,072 bits beyond 2030 (ANSSI), the NSA profiles (CNSA 1.0 sizes meanwhile:
  RSA 3072+, P-384, P-521; CNSA 2.0: ML-DSA-87, ML-KEM-1024, LMS/XMSS) and the CA/Browser Forum limits on public
  TLS certificates (200 days from 15 March 2026, 100 from 15 March 2027, 47 from 15 March 2029).

It reads the DER itself instead of going through `CertificateFactory`, so it also reports algorithms the running
JDK does not know (SLH-DSA, LMS, composite keys). No dependency.

```
./gradlew :pqc-cert-audit:test
./gradlew :pqc-cert-audit:run --args="certificates.pem"
./gradlew :pqc-cert-audit:run --args="--host example.com"
```

With `--host` it opens a TLS connection (`SSLSocket`, SNI) and audits the chain the server actually presents,
leaf, intermediates and root if sent, and prints the TLS version and cipher suite. The online checker cannot open
a connection from the browser, so it reads the site's valid certificates from the Certificate Transparency logs
(Cert Spotter) instead.

Exit code: 1 if a certificate has an error (expired, short RSA key, SHA-1), 2 if one is quantum-vulnerable and
valid after 2030, 0 otherwise.

Same rules as the free online checker:
[Certificats et post-quantique](https://scopas.fr/outils/certificats-post-quantique/) ·
[Post-quantum certificate checker](https://scopas.fr/en/tools/post-quantum-certificate-checker/).
The certificates in `src/test/resources/certs` are fictional (`*.exemple.test`), made with the JDK 25 keytool,
ML-DSA-65 included.

A helper, not a security audit: it does not check the chain of trust, revocation or a server's TLS
configuration. For the key exchange (the "harvest now, decrypt later" risk) see [`pqc-java`](../pqc-java).
