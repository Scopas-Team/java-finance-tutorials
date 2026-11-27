# Java finance tutorials

Runnable code for the Java tutorials of the [SCOPAS Dev corner](https://scopas.fr/dev/) ([English](https://scopas.fr/en/dev/)): Java for banking and insurance IT, step by step.

| Project | Tutorial (FR) | Tutorial (EN) |
|---|---|---|
| [`money-bigdecimal`](money-bigdecimal) | [Manipuler de l'argent en Java](https://scopas.fr/dev/java-argent-bigdecimal/) | [Handling money in Java](https://scopas.fr/en/dev/java-money-bigdecimal/) |
| [`rounding-errors`](rounding-errors) | [Erreurs d'arrondi et virgule flottante](https://scopas.fr/dev/erreurs-arrondi-virgule-flottante/) | [Rounding errors and floating point](https://scopas.fr/en/dev/rounding-errors-floating-point/) |
| [`strata-business-days`](strata-business-days) | [Jours ouvrés et conventions avec Strata](https://scopas.fr/dev/jours-ouvres-conventions-strata/) | [Business days and day counts with Strata](https://scopas.fr/en/dev/business-days-day-counts-strata/) |
| [`virtual-threads`](virtual-threads) | [Threads virtuels](https://scopas.fr/dev/threads-virtuels-java/) | [Virtual threads](https://scopas.fr/en/dev/java-virtual-threads/) |
| [`dora-resilience4j`](dora-resilience4j) | [DORA pour les développeurs Java](https://scopas.fr/dev/dora-developpeurs-java-resilience4j/) | [DORA for Java developers](https://scopas.fr/en/dev/dora-java-developers-resilience4j/) |
| [`spring-boot-payments`](spring-boot-payments) | [API de virements avec Spring Boot](https://scopas.fr/dev/api-virements-spring-boot/) | [Payments API with Spring Boot](https://scopas.fr/en/dev/spring-boot-payment-api/) |

More tutorials are added as their code is ready.

`spring-boot-payments` runs its API tests on an in-memory H2 database with a mocked Kafka; `TransferIdempotencyIT` repeats the key test on a real PostgreSQL with Testcontainers and is skipped when Docker is not available.

The code is in English; the French tutorials use French names in their snippets.

## Build and test

Requirements: JDK 25. Gradle is provided by the wrapper.

```bash
./gradlew build          # compiles every project and runs the tests
./gradlew :rounding-errors:test
```


## Licence

**Free to use**, including in commercial and closed-source software: copy it, change it, ship it. The code is under the [Apache License 2.0](LICENSE) (Copyright 2026 SCOPAS); just keep the licence and NOTICE files when you redistribute it. The tutorial texts on scopas.fr are © SCOPAS, all rights reserved.

SCOPAS is an IT services and consulting firm specialising in banking and insurance, in Paris: [scopas.fr](https://scopas.fr/).
