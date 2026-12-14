/** @type {import('next').NextConfig} */

// Where the Spring Boot backend lives. Browser calls to /api/* are proxied there by Next.js,
// so the app and the API share one origin and the backend's login cookies work unchanged.
const BACKEND_URL = (process.env.BACKEND_URL || 'http://localhost:8000').replace(/\/+$/, '');

const nextConfig = {
  reactStrictMode: true,
  async rewrites() {
    return [{ source: '/api/:path*', destination: `${BACKEND_URL}/api/:path*` }];
  },
};

export default nextConfig;
