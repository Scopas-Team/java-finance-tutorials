#include "BlackScholes.hpp"

#include <cmath>
#include <stdexcept>

namespace pricing {

namespace {
double normCdf(double x) { return 0.5 * std::erfc(-x / std::sqrt(2.0)); }
}  // namespace

BlackScholes::BlackScholes(double spot, double strike, double vol, double rate, double maturity)
    : spot_(spot), strike_(strike), vol_(vol), rate_(rate), maturity_(maturity) {
    if (spot <= 0 || strike <= 0) throw std::invalid_argument("spot and strike must be positive");
    if (vol <= 0) throw std::invalid_argument("volatility must be positive");
    if (maturity <= 0) throw std::invalid_argument("maturity must be positive");
}

double BlackScholes::call() const {
    double sqrtT = std::sqrt(maturity_);
    double d1 = (std::log(spot_ / strike_) + (rate_ + 0.5 * vol_ * vol_) * maturity_) / (vol_ * sqrtT);
    double d2 = d1 - vol_ * sqrtT;
    return spot_ * normCdf(d1) - strike_ * std::exp(-rate_ * maturity_) * normCdf(d2);
}

double BlackScholes::put() const {
    // put-call parity
    return call() - spot_ + strike_ * std::exp(-rate_ * maturity_);
}

Curve::Curve(const double* times, const double* rates, int n) : times_(times, times + n), rates_(rates, rates + n) {
    if (n < 1) throw std::invalid_argument("empty curve");
}

double Curve::discount(double t) const {
    double r;
    if (t <= times_.front()) {
        r = rates_.front();
    } else if (t >= times_.back()) {
        r = rates_.back();
    } else {
        std::size_t i = 1;
        while (times_[i] < t) ++i;
        double w = (t - times_[i - 1]) / (times_[i] - times_[i - 1]);
        r = rates_[i - 1] + w * (rates_[i] - rates_[i - 1]);
    }
    return std::exp(-r * t);
}

}  // namespace pricing
