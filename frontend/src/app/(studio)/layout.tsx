import type { ReactNode } from 'react';
import { StaffApp } from '@/components/StaffApp';

export default function StudioLayout({ children }: { children: ReactNode }) {
  return <StaffApp>{children}</StaffApp>;
}
