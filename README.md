# Java finance tutorials

Runnable code for the Java tutorials of the [SCOPAS Dev corner](https://scopas.fr/dev/) ([English](https://scopas.fr/en/dev/)): Java for banking and insurance IT, step by step.

| Project | Tutorial (FR) | Tutorial (EN) |
|---|---|---|
| [`money-bigdecimal`](money-bigdecimal) | [Manipuler de l'argent en Java](https://scopas.fr/dev/java-argent-bigdecimal/) | [Handling money in Java](https://scopas.fr/en/dev/java-money-bigdecimal/) |
| [`rounding-errors`](rounding-errors) | [Erreurs d'arrondi et virgule flottante](https://scopas.fr/dev/erreurs-arrondi-virgule-flottante/) | [Rounding errors and floating point](https://scopas.fr/en/dev/rounding-errors-floating-point/) |

More tutorials are added as their code is ready.

The code is in English; the French tutorials use French names in their snippets.

## Build and test

Requirements: JDK 25. Gradle is provided by the wrapper.

```bash
./gradlew build          # compiles every project and runs the tests
./gradlew :rounding-errors:test
```


## Licence

Code: [Apache License 2.0](LICENSE), Copyright 2026 SCOPAS. The tutorial texts on scopas.fr are © SCOPAS, all rights reserved.

SCOPAS is an IT services and consulting firm specialising in banking and insurance, in Paris: [scopas.fr](https://scopas.fr/).
