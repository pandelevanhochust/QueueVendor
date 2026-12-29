import { CinemaStudioShowcase } from '@/components/explore/CinemaStudioShowcase';

export default async function ExploreStudioPage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  return <CinemaStudioShowcase listingId={id} />;
}
