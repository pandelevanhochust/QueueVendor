'use client';

import { App, ConfigProvider } from 'antd';
import enUS from 'antd/locale/en_US';
import viVN from 'antd/locale/vi_VN';
import type { ReactNode } from 'react';
import { useLanguage } from './I18nProvider';

/** WCAG 2.1 AA brand theme with Be Vietnam Pro typography and bilingual Ant Design locales. */
export function AntdProvider({ children }: { children: ReactNode }) {
  const { language } = useLanguage();

  return (
    <ConfigProvider
      locale={language === 'en' ? enUS : viVN}
      theme={{
        token: {
          colorPrimary: '#2d6243',
          colorPrimaryHover: '#234f35',
          colorPrimaryActive: '#1c402b',
          colorText: '#1e2d24',
          colorTextSecondary: '#526056',
          colorBorder: '#76857a',
          colorBorderSecondary: '#d4dcd5',
          colorBgLayout: '#f5f7f3',
          colorSuccess: '#1f6339',
          colorWarning: '#9a5b13',
          colorError: '#b42318',
          colorInfo: '#1d5ea8',
          borderRadius: 10,
          controlHeight: 44,
          fontSize: 14,
          fontFamily: "var(--font-be-vietnam-pro), 'Be Vietnam Pro', system-ui, -apple-system, sans-serif",
        },
        components: {
          Modal: { borderRadiusLG: 16 },
          Button: {
            fontWeight: 600,
            controlHeight: 44,
            controlHeightSM: 44,
            colorLink: '#245237',
            colorLinkHover: '#193b27',
          },
          Input: {
            controlHeight: 44,
            colorBorder: '#76857a',
          },
          Segmented: {
            trackBg: '#e8eee7',
            itemSelectedBg: '#ffffff',
            itemSelectedColor: '#1e2d24',
            itemColor: '#3f4f45',
            controlHeight: 44,
          },
        },
      }}
    >
      <App>{children}</App>
    </ConfigProvider>
  );
}
