import { ref, shallowRef } from "vue";
import { errMessage, http } from "./api";
import type { ApiResponse, Page } from "../types";

export const preferenceOptions = ["自然风景", "拍照", "美食", "古镇", "休闲"];
export const dietaryOptions = ["少辣", "不吃香菜", "不吃葱"];
export const hotelLevelOptions = ["舒适型", "高档型", "经济型"];

export interface Profile {
  nickname: string;
  avatar: string;
  departure: string;
  pace: string;
  hotelLevel: string;
  interests: string[];
  dietary: string[];
}
export interface Account {
  username: string;
  admin: boolean;
  createdAt: string;
  profile: Profile;
}
export interface Member extends Omit<Account, "profile"> {
  id: number;
  nickname: string | null;
  banned: boolean;
}
export interface Stats {
  users: number;
  trips: number;
  published: number;
  pending: number;
  trend: { date: string; users: number; trips: number; chat: number; form: number; favorites: number }[];
  ratings: { count: number; average: number | null; pending: number };
  destinations: { name: string; count: number }[];
}
export interface Feedback {
  id: number;
  username: string;
  category: string;
  rating: number;
  content: string;
  reply: string | null;
  createdAt: string;
  repliedAt: string | null;
}
export interface Announcement {
  id: number;
  title: string;
  content: string;
  createdAt: string;
  publishedAt: string | null;
}

export const stamp = (date: string) => date.slice(0, 16).replace("T", " ");
export async function portal<T>(path: string, method = "GET", body?: unknown, params?: object) {
  const { data } = await http.request<ApiResponse<T>>({ url: "/api/" + path, method, data: body, params });
  return data.data;
}

export function useAction() {
  const busy = ref(false);
  const error = ref("");
  const message = ref("");
  async function run(task: () => Promise<void>, success = "") {
    if (busy.value) return;
    busy.value = true;
    error.value = message.value = "";
    try {
      await task();
      message.value = success;
    } catch (e) {
      error.value = errMessage(e, "暂时无法完成操作，请稍后重试");
    } finally {
      busy.value = false;
    }
  }
  return { busy, error, message, run };
}

export function useList<T>(path: string, filters = (): object => ({})) {
  const action = useAction();
  const page = shallowRef<Page<T>>();
  async function refresh(index = 0) {
    const result = await portal<Page<T>>(path, "GET", undefined, { ...filters(), page: index });
    if (index > 0 && !result.content.length) return refresh(index - 1);
    page.value = result;
  }
  const load = (index = 0) => action.run(() => refresh(index));
  void load();
  return { ...action, page, load, refresh };
}
