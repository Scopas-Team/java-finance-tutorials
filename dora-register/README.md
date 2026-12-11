# dora-register: check a DORA register of information before sending it

Checks a DORA register of information (Article 28(3) of Regulation (EU) 2022/2554) in the format the
competent authorities collect it: the EBA **plain-csv** reporting package (a zip holding
`META-INF/reportPackage.json`, `reports/report.json`, `parameters.csv`, `FilingIndicators.csv` and one CSV per
template, `b_01.01.csv` to `b_99.01.csv`). In France it goes to the ACPR through OneGate once a year.

Same rules as the free online checker:
[Vérifier un registre d'informations DORA](https://scopas.fr/outils/registre-information-dora/) ·
[DORA register of information checker](https://scopas.fr/en/tools/dora-register-of-information-checker/).

```
./gradlew :dora-register:test
./gradlew :dora-register:run --args="path/to/EXEMPLEBANQUESA00123.CON_FR_DORA010100_DORA_2025-12-31_20260310093000000.zip"
```

The command exits with 1 when a blocking problem is found, so it can stop a pipeline before the upload.

## What is checked

| Severity | Rules | Source |
|---|---|---|
| **BLOCKING** | file name (101, 104, 105, 109, 111), UTF-8 (306), required files (701), report package and entry point (505), parameters (714, 723, 320), filing indicators (702 to 705, 510, 808), table file names (720), CSV structure (809, 801, 802), keys (805, 806), formats (330 dates, 331 integers, 305 amounts, 333 true columns), closed lists (503), links between templates (807) | EBA, *Overview of the RoI reporting technical checks and validation rules* (28 April 2025) |
| **WARNING** | EBA validation rules v8803, v8804, v8805, v8816, v8817, v8818, v8821, v8825, v22913, v23716; mandatory fields; conditional fields of the ITS (critical or important functions, data storage, termination, supply chain rank, branches); LEI check digits | EBA validation rules (DPM 4.0); Implementing Regulation (EU) 2024/2956, Annex I |
| **ADVICE** | arrangements without B_02.02 rows, providers never used, missing B_07.01 assessments, dates out of order | SCOPAS |

## How it is built

- `dora-roi-spec.tsv` (resource) is the single source of truth: the 15 templates, 101 columns with their
  EBA DPM 4.0 codes (they differ from the ITS for B_06.01, and B_02.03, B_03.01 and B_03.03 carry a `true`
  column), types, mandatory flags, the closed lists of codes (`eba_GA:FR`, `eba_CU:EUR`, `eba_TA:S17`…), the
  key columns and the 23 links between templates. It was generated from the ITS (EN and FR texts) and the EBA
  *List of possible values for all data fields with drop downs* (3 March 2025). The online checker reads
  the same file.
- `RoiValidator` holds the rules; `RoiPackage` reads a zip or a folder; `Csv` is a small RFC 4180 reader.
- `src/test/resources/sample` is a fictional register (Banque Exemple SA, its IT subsidiary, a cloud provider
  and its subcontractor, two functions, four arrangements) that passes every check. The tests break it one
  rule at a time. The LEIs are fictional (`EXEMPLE…`) with valid check digits.

## Limits

A pre-check, not the authority's validation. The EBA also checks LEIs against the GLEIF database and EUIDs
against BRIS, which this code does not (it checks the ISO 17442 check digits only). The column codes and lists
follow the EBA reporting framework 4.0 used for the 2025 and 2026 reports: recheck them when the EBA publishes
a new framework, and check your authority's instructions (for the ACPR, instruction 2025-I-12) for the date and
the channel.
