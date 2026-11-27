import rateLimit from 'express-rate-limit';

export function buildAccountKey(req) {
  if (req?.user?.id) {
    return `user:${req.user.id}`;
  }
  return `ip:${req?.ip || 'unknown'}`;
}

function buildLimiter({ windowMs, max, message, keyGenerator }) {
  const options = {
    windowMs,
    max,
    standardHeaders: true,
    legacyHeaders: false,
    message: {
      error: {
        code: 'RATE_LIMITED',
        message
      }
    }
  };
  if (keyGenerator) {
    options.keyGenerator = keyGenerator;
  }
  return rateLimit(options);
}

export const generalApiLimiter = buildLimiter({
  windowMs: 15 * 60 * 1000,
  max: 300,
  message: 'Too many requests from this IP. Please slow down and try again shortly.'
});

export const authRateLimiter = buildLimiter({
  windowMs: 15 * 60 * 1000,
  max: 25,
  message: 'Too many authentication attempts. Please wait 15 minutes before trying again.'
});

export const requestSubmitIpLimiter = buildLimiter({
  windowMs: 60 * 60 * 1000,
  max: 20,
  message: 'Too many assistance requests submitted from this IP. Please try again later.'
});

export const requestSubmitAccountLimiter = buildLimiter({
  windowMs: 60 * 60 * 1000,
  max: 10,
  keyGenerator: buildAccountKey,
  message: 'Your account has reached the hourly limit for submitting assistance requests. Please try again later.'
});

export const uploadRateLimiter = buildLimiter({
  windowMs: 60 * 60 * 1000,
  max: 40,
  message: 'Image upload limit reached for this IP. Please try again later.'
});

export const uploadAccountLimiter = buildLimiter({
  windowMs: 60 * 60 * 1000,
  max: 30,
  keyGenerator: buildAccountKey,
  message: 'Your account has reached the hourly image upload limit. Please try again later.'
});

export const ssvRateLimiter = buildLimiter({
  windowMs: 5 * 60 * 1000,
  max: 120,
  message: 'Too many SSV verification callbacks.'
});

export const contactOfferIpLimiter = buildLimiter({
  windowMs: 60 * 60 * 1000,
  max: 40,
  message: 'Too many help offers submitted from this IP. Please try again later.'
});

export const contactOfferAccountLimiter = buildLimiter({
  windowMs: 60 * 60 * 1000,
  max: 20,
  keyGenerator: buildAccountKey,
  message: 'Your account has reached the hourly limit for submitting help offers. Please try again later.'
});

export const contactConsentAccountLimiter = buildLimiter({
  windowMs: 60 * 60 * 1000,
  max: 60,
  keyGenerator: buildAccountKey,
  message: 'Too many contact consent actions. Please try again shortly.'
});
