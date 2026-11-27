#include "pricer_api.h"

#include <exception>

#include "BlackScholes.hpp"   // the existing C++ code

extern "C" {

int call_price(double spot, double strike, double vol, double rate, double maturity, double* price) {
    try {
        *price = pricing::BlackScholes(spot, strike, vol, rate, maturity).call();
        return 0;
    } catch (const std::exception&) {
        return 1;   // no C++ exception may cross the boundary
    }
}

double discount_factor(const double* times, const double* rates, int n, double t) {
    try {
        return pricing::Curve(times, rates, n).discount(t);
    } catch (const std::exception&) {
        return -1.0;   // an impossible discount factor signals the error
    }
}

}
