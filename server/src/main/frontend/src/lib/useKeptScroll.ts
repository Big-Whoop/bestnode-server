import { useCallback } from 'react';

/**
 * A ref for a scrolling element that keeps its scroll position under `key` for the browser tab. Its position is
 * put back once its content is high enough again, so it survives a page that is built anew, such as the game
 * page when another game of the tournament is opened; scrolling by hand ends the putting back.
 */
export function useKeptScroll(key: string | null): (element: HTMLElement | null) => (() => void) | undefined {
  return useCallback(
    (element: HTMLElement | null) => {
      if (!element || !key) {
        return undefined;
      }
      const storageKey = `bestnode.scroll.${key}`;
      let wanted = Number(window.sessionStorage.getItem(storageKey) ?? '0');
      const restore = () => {
        if (wanted > 0) {
          element.scrollTop = wanted;
          if (element.scrollTop >= wanted - 1) {
            wanted = 0;
          }
        }
      };
      const byHand = () => {
        wanted = 0;
      };
      const onScroll = () => {
        if (wanted === 0) {
          window.sessionStorage.setItem(storageKey, String(Math.round(element.scrollTop)));
        }
      };
      const resized = new ResizeObserver(restore);
      resized.observe(element);
      const changed = new MutationObserver(restore);
      changed.observe(element, { childList: true, subtree: true });
      element.addEventListener('scroll', onScroll);
      element.addEventListener('wheel', byHand, { passive: true });
      element.addEventListener('touchstart', byHand, { passive: true });
      element.addEventListener('keydown', byHand);
      element.addEventListener('pointerdown', byHand);
      restore();
      return () => {
        resized.disconnect();
        changed.disconnect();
        element.removeEventListener('scroll', onScroll);
        element.removeEventListener('wheel', byHand);
        element.removeEventListener('touchstart', byHand);
        element.removeEventListener('keydown', byHand);
        element.removeEventListener('pointerdown', byHand);
      };
    },
    [key],
  );
}
