# Calling C++ from Java with the FFM API

Code for the tutorial [Appeler une bibliothèque C++ depuis Java avec l'API FFM](https://scopas.fr/dev/appeler-cpp-depuis-java-ffm/) ([English](https://scopas.fr/en/dev/call-cpp-from-java-ffm/)).

- `cpp/`: the "existing" C++ pricer (`BlackScholes`, `Curve`) and its C interface `pricer_api`.
- `src/main/java`: `Pricer`, the Java side with `Linker`, `SymbolLookup` and `Arena`. No JNI, no generated C code.

## Build the native library

```bash
# Linux
mkdir -p build/native && g++ -shared -fPIC -O2 -o build/native/libpricer.so cpp/pricer_api.cpp cpp/BlackScholes.cpp
# macOS
mkdir -p build/native && clang++ -shared -fPIC -O2 -std=c++17 -o build/native/libpricer.dylib cpp/pricer_api.cpp cpp/BlackScholes.cpp
```

```bat
:: Windows, from a "Developer Command Prompt for VS"
mkdir build\native
cl /LD /O2 /EHsc cpp\pricer_api.cpp cpp\BlackScholes.cpp /Fe:build\native\pricer.dll
```

Then `../gradlew test`. Without the library, the pricer tests are skipped; `StandardLibraryTest` still shows the FFM API at work by calling the C standard library. The GitHub Actions build compiles the library on Linux and runs every test.
