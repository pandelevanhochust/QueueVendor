'use client';

import { App, ConfigProvider } from 'antd';
import viVN from 'antd/locale/vi_VN';
import type { ReactNode } from 'react';

/** Brand theme: the original page's green palette and rounded controls. */
export function AntdProvider({ children }: { children: ReactNode }) {
  return (
    <ConfigProvider
      locale={viVN}
      theme={{
        token: {
          colorPrimary: '#3d7655',
          colorText: '#24342b',
          colorTextSecondary: '#7d897f',
          colorBorder: '#e8ece6',
          colorBgLayout: '#f5f7f3',
          borderRadius: 9,
          fontSize: 14,
          fontFamily: "var(--font-dm), 'DM Sans', sans-serif",
        },
        components: {
          Modal: { borderRadiusLG: 16 },
          Button: { fontWeight: 600 },
          Segmented: { trackBg: '#edf1eb', itemSelectedBg: '#ffffff', itemSelectedColor: '#35463b' },
        },
      }}
    >
      <App>{children}</App>
    </ConfigProvider>
  );
}
