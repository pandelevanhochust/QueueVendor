import type { Metadata, Viewport } from 'next';
import { DM_Sans, Manrope } from 'next/font/google';
import { AntdRegistry } from '@ant-design/nextjs-registry';
import { AntdProvider } from '@/components/AntdProvider';
import './globals.css';

const dm = DM_Sans({ subsets: ['latin', 'latin-ext'], variable: '--font-dm', display: 'swap' });
const manrope = Manrope({ subsets: ['latin', 'latin-ext', 'vietnamese'], variable: '--font-manrope', display: 'swap' });

export const metadata: Metadata = {
  title: 'Favori Foto · Quản lý phòng',
  description: 'Hàng chờ và quản lý phòng chụp ảnh Favori Foto',
};

export const viewport: Viewport = { width: 'device-width', initialScale: 1 };

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="vi" className={`${dm.variable} ${manrope.variable}`}>
      <body>
        <AntdRegistry>
          <AntdProvider>{children}</AntdProvider>
        </AntdRegistry>
      </body>
    </html>
  );
}
