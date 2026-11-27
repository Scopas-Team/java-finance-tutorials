// The "existing" C++ pricing code that the tutorial calls from Java. Plain C++, no Java in sight.
#pragma once

#include <vector>

namespace pricing {

class BlackScholes {
public:
    BlackScholes(double spot, double strike, double vol, double rate, double maturity);
    double call() const;
    double put() const;

private:
    double spot_, strike_, vol_, rate_, maturity_;
};

/** A zero-coupon curve: linear interpolation of continuously compounded zero rates. */
class Curve {
public:
    Curve(const double* times, const double* rates, int n);
    double discount(double t) const;

private:
    std::vector<double> times_, rates_;
};

}  // namespace pricing
