import fs from 'node:fs';
import path from 'node:path';

/** @type {import('next').NextConfig} */

const BACKEND_URL = (process.env.BACKEND_URL || 'http://localhost:8000').replace(/\/+$/, '');

function resolveTurbopackRoot() {
  const cwd = process.cwd();
  const nm = path.join(cwd, 'node_modules');
  try {
    const realNm = fs.realpathSync(nm);
    if (!realNm.startsWith(cwd + path.sep)) {
      const a = cwd.split(path.sep);
      const b = realNm.split(path.sep);
      const common = [];
      for (let i = 0; i < Math.min(a.length, b.length) && a[i].toLowerCase() === b[i].toLowerCase(); i++) {
        common.push(a[i]);
      }
      if (common.length > 0) return common.join(path.sep) + (common.length === 1 ? path.sep : '');
    }
  } catch {
    /* normal non-symlinked node_modules */
  }
  return undefined;
}

const turbopackRoot = resolveTurbopackRoot();

const nextConfig = {
  reactStrictMode: true,
  ...(turbopackRoot ? { turbopack: { root: turbopackRoot } } : {}),
  // The Docker image sets NEXT_OUTPUT=standalone for a minimal runtime bundle; local dev/start are unaffected.
  ...(process.env.NEXT_OUTPUT === 'standalone' ? { output: 'standalone' } : {}),
  async rewrites() {
    return [{ source: '/api/:path*', destination: `${BACKEND_URL}/api/:path*` }];
  },
};

export default nextConfig;
