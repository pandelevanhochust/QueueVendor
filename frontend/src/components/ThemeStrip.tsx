import type { RoomTheme } from '@/lib/types';

/** Row of Theme previews with their names. Themes without an image show their initial. */
export function ThemeStrip({ themes }: { themes?: RoomTheme[] }) {
  if (!themes || themes.length === 0) return null;
  return (
    <ul className="theme-strip">
      {themes.map((theme) => (
        <li key={theme.id} className="theme-strip-item">
          {theme.previewUrl ? (
            // eslint-disable-next-line @next/next/no-img-element -- the bucket host is only known at runtime
            <img src={theme.previewUrl} alt="" className="theme-thumb" loading="lazy" />
          ) : (
            <span className="theme-thumb theme-thumb--empty" aria-hidden="true">
              {theme.name.charAt(0).toUpperCase()}
            </span>
          )}
          <span>{theme.name}</span>
        </li>
      ))}
    </ul>
  );
}
