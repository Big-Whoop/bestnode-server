import { useCallback } from 'react';
/** How long a new page waits for its content to reach the kept position. */
const RESTORE_FOR_MS = 5_000;
/**
 * A ref for a scrolling element that keeps its scroll position under `key` for the browser tab. Its position is
 * put back once its content is high enough again, so it survives a page that is built anew, such as the game
 * page when another game of the tournament is opened; scrolling by hand ends the putting back.
 */
export function useKeptScroll(key) {
    return useCallback((element) => {
        if (!element || !key) {
            return undefined;
        }
        const storageKey = `bestnode.scroll.${key}`;
        let wanted = Number(window.sessionStorage.getItem(storageKey) ?? '0');
        // Only once the position can be reached, so the column never jumps to the bottom of a part of its content.
        const restore = () => {
            if (wanted > 0 && element.scrollHeight - element.clientHeight >= wanted - 1) {
                element.scrollTop = wanted;
                wanted = 0;
            }
        };
        // A position the content never reaches again (a higher window, a shorter tournament) is given up.
        const giveUp = window.setTimeout(() => {
            wanted = 0;
        }, RESTORE_FOR_MS);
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
            window.clearTimeout(giveUp);
            resized.disconnect();
            changed.disconnect();
            element.removeEventListener('scroll', onScroll);
            element.removeEventListener('wheel', byHand);
            element.removeEventListener('touchstart', byHand);
            element.removeEventListener('keydown', byHand);
            element.removeEventListener('pointerdown', byHand);
        };
    }, [key]);
}
