import { describe, expect, it } from 'vitest';
import { parseSignal } from './notification-stream';
import { describeUserAgent } from './api/account-recovery.api';

describe('parseSignal', () => {
  it('returns the data of the wanted event type only', () => {
    expect(parseSignal<{ shipmentId: string }>('event:chat\ndata:{"shipmentId":"s1"}', 'chat')).toEqual({ shipmentId: 's1' });
    expect(parseSignal('event:notification\ndata:{"id":"x"}', 'chat')).toBeNull();
    expect(parseSignal(':hb', 'chat')).toBeNull();
    expect(parseSignal('event:chat\ndata:not json', 'chat')).toBeNull();
  });
});

describe('describeUserAgent', () => {
  it('names browser and platform', () => {
    expect(describeUserAgent('Mozilla/5.0 (Windows NT 10.0) AppleWebKit/537.36 Chrome/130.0 Safari/537.36')).toBe('Chrome trên Windows');
    expect(describeUserAgent('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile/15E148 Safari/604.1')).toBe('Safari trên iOS');
    expect(describeUserAgent(null)).toBe('Thiết bị không xác định');
  });
});
