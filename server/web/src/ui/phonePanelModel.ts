// Pure decisions for the phone panel, kept out of the component so a unit test can run them.
export interface SyncDeviceLike {
  user_id: string;
  platform: string | null;
  revoked_at: string | null;
}

/** The phones that count for one person: not revoked, and not a TV paired to the Hub. */
export function phonesOf<T extends SyncDeviceLike>(devices: T[], userId: string): T[] {
  return devices.filter((d) => d.user_id === userId && !d.revoked_at && d.platform !== "tv");
}

/** Make the first pairing code only when the device list is loaded and says no phone yet.
 *  Before the list arrives "no phone" is not known, and a code made then is a code for a
 *  person who already has a phone. */
export function wantsFirstCode(loaded: boolean, phoneCount: number): boolean {
  return loaded && phoneCount === 0;
}
