import type { Metadata, Viewport } from 'next';
import { Be_Vietnam_Pro } from 'next/font/google';
import { AntdRegistry } from '@ant-design/nextjs-registry';
import { AntdProvider } from '@/components/AntdProvider';
import { I18nProvider } from '@/components/I18nProvider';
import { AuthProvider } from '@/context/AuthContext';
import './globals.css';

const beVietnamPro = Be_Vietnam_Pro({
  subsets: ['latin', 'latin-ext', 'vietnamese'],
  weight: ['400', '500', '600', '700', '800'],
  variable: '--font-be-vietnam-pro',
  display: 'swap',
});

export const metadata: Metadata = {
  title: 'Favori Foto · Quản lý hàng chờ Studio',
  description: 'Nền tảng hàng chờ và quản lý phòng chụp ảnh Favori Foto',
};

export const viewport: Viewport = {
  width: 'device-width',
  initialScale: 1,
  viewportFit: 'cover',
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="vi" className={beVietnamPro.variable}>
      <body>
        <AntdRegistry>
          <I18nProvider>
            <AntdProvider>
              <AuthProvider>{children}</AuthProvider>
            </AntdProvider>
          </I18nProvider>
        </AntdRegistry>
      </body>
    </html>
  );
}
