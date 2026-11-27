/* The C interface exposed to Java: plain C types, no C++ classes or exceptions across the boundary. */
#pragma once

#ifdef _WIN32
#define PRICER_API __declspec(dllexport)
#else
#define PRICER_API
#endif

#ifdef __cplusplus
extern "C" {
#endif

/* Returns 0 on success, an error code otherwise; the price is written to *price. */
PRICER_API int call_price(double spot, double strike, double vol, double rate, double maturity, double* price);

/* Discount factor at time t from a zero curve of n points. */
PRICER_API double discount_factor(const double* times, const double* rates, int n, double t);

#ifdef __cplusplus
}
#endif
