import crypto from 'node:crypto';

let argon2Module = null;
try {
  argon2Module = (await import('argon2')).default;
} catch {
  // Fallback to Node built-in scrypt if native argon2 addon is not built in the environment
  argon2Module = null;
}

const SCRYPT_KEYLEN = 64;
const SCRYPT_PARAMS = { N: 16384, r: 8, p: 1 };

export async function hashPassword(plainPassword) {
  if (argon2Module) {
    return argon2Module.hash(plainPassword, {
      type: argon2Module.argon2id,
      memoryCost: 65536,
      timeCost: 3,
      parallelism: 1
    });
  }
  const salt = crypto.randomBytes(16).toString('hex');
  const derived = await new Promise((resolve, reject) => {
    crypto.scrypt(plainPassword, salt, SCRYPT_KEYLEN, SCRYPT_PARAMS, (err, key) => {
      if (err) reject(err);
      else resolve(key);
    });
  });
  return `scrypt$${salt}$${derived.toString('hex')}`;
}

export async function verifyPassword(storedHash, plainPassword) {
  if (!storedHash || !plainPassword) return false;
  if (storedHash.startsWith('$argon2')) {
    if (!argon2Module) return false;
    try {
      return await argon2Module.verify(storedHash, plainPassword);
    } catch {
      return false;
    }
  }
  if (storedHash.startsWith('scrypt$')) {
    const parts = storedHash.split('$');
    if (parts.length !== 3) return false;
    const [, salt, expectedHex] = parts;
    const derived = await new Promise((resolve, reject) => {
      crypto.scrypt(plainPassword, salt, SCRYPT_KEYLEN, SCRYPT_PARAMS, (err, key) => {
        if (err) reject(err);
        else resolve(key);
      });
    });
    const expected = Buffer.from(expectedHex, 'hex');
    if (expected.length !== derived.length) return false;
    return crypto.timingSafeEqual(expected, derived);
  }
  return false;
}

export function sha256Hex(value) {
  return crypto.createHash('sha256').update(value).digest('hex');
}

export function generateOpaqueToken(bytes = 32) {
  return crypto.randomBytes(bytes).toString('hex');
}
