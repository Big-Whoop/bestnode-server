import { cn } from '@/lib/utils';

/**
 * A site page's text (F47). The HTML comes from the server, which renders the admins' Markdown and escapes any HTML
 * in it (ADR 0063), so it is inserted as it is. Styled with the palette's named colours only.
 */
export function PageHtml({ html, className }: { html: string; className?: string }) {
  return (
    <div
      data-page-html
      className={cn(
        'flex flex-col gap-3 text-sm leading-relaxed',
        '[&_h1]:text-xl [&_h1]:font-semibold [&_h2]:mt-2 [&_h2]:text-lg [&_h2]:font-semibold [&_h3]:font-semibold',
        '[&_a]:text-primary [&_a]:underline [&_ul]:list-disc [&_ul]:pl-5 [&_ol]:list-decimal [&_ol]:pl-5',
        '[&_code]:rounded [&_code]:bg-muted [&_code]:px-1 [&_blockquote]:border-l-2 [&_blockquote]:border-border [&_blockquote]:pl-3',
        '[&_table]:w-full [&_table]:border-collapse [&_td]:border [&_td]:border-border [&_td]:px-2 [&_td]:py-1',
        '[&_th]:border [&_th]:border-border [&_th]:px-2 [&_th]:py-1 [&_th]:text-left [&_hr]:border-border',
        className,
      )}
      dangerouslySetInnerHTML={{ __html: html }}
    />
  );
}
