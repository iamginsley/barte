// One way to send a push, whatever phone it goes to: APNs for iPhones, FCM for Android.
import { type ApnsConfig, apnsConfig, type Device as ApplePhone, type Outcome, send as sendApns } from "./apns";
import { type FcmConfig, fcmConfig, sendFcm } from "./fcm";
import type { Message } from "./messages";

export interface Device extends ApplePhone {
  /** Missing in rows from before Android existed: those are iPhones. */
  platform?: "ios" | "android";
}

/** Either service may be missing; its phones are then left out. */
export interface PushConfig {
  apns?: ApnsConfig;
  fcm?: FcmConfig;
}

/** Undefined when nothing can be sent at all. */
export function pushConfig(env: NodeJS.ProcessEnv = process.env): PushConfig | undefined {
  const config = { apns: apnsConfig(env), fcm: fcmConfig(env) };
  return config.apns || config.fcm ? config : undefined;
}

export type Send = (device: Device, message: Message, config: PushConfig) => Promise<Outcome>;

export const send: Send = async (device, message, config) => {
  if (device.platform === "android") return config.fcm ? sendFcm(device.token, message, config.fcm) : "failed";
  return config.apns ? sendApns(device, message, config.apns) : "failed";
};
