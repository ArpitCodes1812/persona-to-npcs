import type { Metadata } from 'next';
import './globals.css';

export const metadata: Metadata = {
  title: 'Living Villagers',
  description: 'A Minecraft mod where every villager has a persona, a family and a memory, automatically.',
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en" className="h-full antialiased">
      <body className="min-h-full flex flex-col">{children}</body>
    </html>
  );
}
