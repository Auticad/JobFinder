import { useCallback, useEffect, useRef } from 'react';
import { robotsApi } from '../api/client.js';

/**
 * Controlla ogni 2 secondi un'esecuzione in corso e chiama onDone quando termina.
 * Restituisce watch(robotId, runId) per iniziare a seguirne una.
 */
export default function useRunPolling(onDone) {
  const timers = useRef({});
  const onDoneRef = useRef(onDone);
  onDoneRef.current = onDone;

  const watch = useCallback((robotId, runId) => {
    if (timers.current[runId]) return;
    const tick = async () => {
      try {
        const run = await robotsApi.runDetail(robotId, runId);
        if (run.status !== 'RUNNING') {
          delete timers.current[runId];
          onDoneRef.current?.(robotId, run);
          return;
        }
      } catch {
        // errore temporaneo: si riprova al giro successivo
      }
      timers.current[runId] = setTimeout(tick, 2000);
    };
    timers.current[runId] = setTimeout(tick, 1500);
  }, []);

  useEffect(
    () => () => {
      Object.values(timers.current).forEach(clearTimeout);
      timers.current = {};
    },
    []
  );

  return watch;
}
