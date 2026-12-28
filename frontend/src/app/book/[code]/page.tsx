import type { Metadata } from 'next';
import { BookingApp } from '@/components/booking/BookingApp';

export const metadata: Metadata = {
  title: 'Đặt lịch chụp · Favori Foto',
  robots: { index: false },
};

export default async function BookPage({ params }: { params: Promise<{ code: string }> }) {
  const { code } = await params;
  return <BookingApp code={code} />;
}
