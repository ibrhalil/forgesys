import { useEffect, useRef, useState } from 'react';

/**
 * Auto-refresh (K-55 F6): a 1s countdown owns the interval — reaching zero fires
 * onRefresh and refills. The remaining truth lives in a ref so a manual refresh resets
 * the SAME countdown the interval uses; `remainingMs` state only mirrors it for display.
 * The latest-ref keeps the subscription stable across the caller's inline closures;
 * side effects stay out of state updaters (StrictMode-safe).
 */
export function useAutoRefresh(onRefresh: (() => void) | undefined) {
  const [refreshMs, setRefreshMs] = useState(0);
  const [remainingMs, setRemainingMs] = useState(0);
  const onRefreshRef = useRef(onRefresh);
  const remainingRef = useRef(0);
  useEffect(() => {
    onRefreshRef.current = onRefresh;
  });
  useEffect(() => {
    if (!refreshMs) return;
    remainingRef.current = refreshMs;
    const id = setInterval(() => {
      remainingRef.current -= 1000;
      if (remainingRef.current <= 0) {
        remainingRef.current = refreshMs;
        onRefreshRef.current?.();
      }
      setRemainingMs(remainingRef.current);
    }, 1000);
    return () => clearInterval(id);
  }, [refreshMs]);

  /** Picks an interval (0 = off); the effect above restarts the countdown when it changes. */
  const changeInterval = (ms: number) => {
    if (ms === refreshMs) return;
    setRefreshMs(ms);
    setRemainingMs(ms);
  };

  /** Immediate refresh with the countdown refilled — the chip click and the settings "refresh now" share it. */
  const refreshNow = () => {
    if (!onRefresh) return;
    remainingRef.current = refreshMs;
    setRemainingMs(refreshMs);
    onRefreshRef.current?.();
  };

  return { refreshMs, remainingMs, changeInterval, refreshNow };
}
