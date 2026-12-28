import { useCallback, useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { getErrorMessage } from '../services/apiClient';
import { deviceService } from '../services/deviceService';
import type { DeviceProfile } from '../types/api';

export function useLinkedDevices() {
  const [searchParams, setSearchParams] = useSearchParams();
  const [devices, setDevices] = useState<DeviceProfile[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const requestedDeviceId = (() => {
    const raw = searchParams.get('deviceId');
    if (!raw) {
      return null;
    }
    const parsed = Number(raw);
    return Number.isInteger(parsed) && parsed > 0 ? parsed : null;
  })();

  const [selectedDeviceId, setSelectedDeviceIdState] = useState<number | null>(requestedDeviceId);

  const resolveSelection = useCallback(
    (list: DeviceProfile[], preferredId: number | null): number | null => {
      if (list.length === 0) {
        return null;
      }
      if (preferredId !== null && list.some((d) => d.id === preferredId)) {
        return preferredId;
      }
      return list[0].id;
    },
    [],
  );

  useEffect(() => {
    let active = true;
    deviceService
      .listDevices()
      .then((list) => {
        if (!active) {
          return;
        }
        setDevices(list);
        setError(null);
        setSelectedDeviceIdState((prev) => resolveSelection(list, requestedDeviceId ?? prev));
      })
      .catch((err) => {
        if (active) {
          setError(getErrorMessage(err));
        }
      })
      .finally(() => {
        if (active) {
          setLoading(false);
        }
      });

    return () => {
      active = false;
    };
  }, [requestedDeviceId, resolveSelection]);

  const reloadDevices = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const list = await deviceService.listDevices();
      setDevices(list);
      setSelectedDeviceIdState((prev) => resolveSelection(list, prev));
    } catch (err) {
      setError(getErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [resolveSelection]);

  const setSelectedDeviceId = useCallback(
    (id: number) => {
      setSelectedDeviceIdState(id);
      const next = new URLSearchParams(searchParams);
      next.set('deviceId', String(id));
      setSearchParams(next, { replace: true });
    },
    [searchParams, setSearchParams],
  );

  return {
    devices,
    loading,
    error,
    selectedDeviceId,
    setSelectedDeviceId,
    reloadDevices,
  };
}
