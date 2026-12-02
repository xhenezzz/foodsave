import type { FoodCategory, PersonalPick, SellThroughForecast, SellThroughRequest } from "./types";

/** Draft form values (strings from inputs) → forecast request, or null while the draft is incomplete. */
export function buildSellThroughRequest(form: {originalPrice: string; foodSavePrice: string; quantity: string; pickupStart: string; pickupEnd: string}, category: FoodCategory): SellThroughRequest | null {
  const originalPrice = Number(form.originalPrice);
  const foodSavePrice = Number(form.foodSavePrice);
  const quantity = Number(form.quantity);
  if (!form.originalPrice || !form.foodSavePrice || !form.quantity) return null;
  if (!Number.isFinite(originalPrice) || !Number.isFinite(foodSavePrice) || !Number.isInteger(quantity)) return null;
  if (originalPrice <= 0 || foodSavePrice <= 0 || foodSavePrice >= originalPrice || quantity < 1 || quantity > 1000) return null;
  const start = new Date(form.pickupStart).getTime();
  const end = new Date(form.pickupEnd).getTime();
  if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) return null;
  return {category, originalPrice, foodSavePrice, quantity, pickupStart: form.pickupStart, pickupEnd: form.pickupEnd};
}

export const percent = (probability: number) => Math.round(Math.min(1, Math.max(0, probability)) * 100);

export type ForecastTone = "high" | "mid" | "low";
export const forecastTone = (probability: number): ForecastTone => probability >= 0.75 ? "high" : probability >= 0.45 ? "mid" : "low";

export function forecastHeadline(forecast: SellThroughForecast): string {
  const tone = forecastTone(forecast.probability);
  if (tone === "high") return "Высокий шанс распродать всё";
  if (tone === "mid") return "Часть порций может остаться";
  return "Есть риск, что предложение не разберут";
}

/** One actionable sentence: raise, lower or keep the discount. */
export function forecastAdvice(forecast: SellThroughForecast): string {
  const {currentDiscountPercent: current, recommendedDiscountPercent: recommended} = forecast;
  const chance = percent(forecast.recommendedProbability);
  const price = `${Math.round(forecast.recommendedPrice).toLocaleString("ru-RU")} ₸`;
  if (recommended > current + 2) return `Скидка ${recommended}% (${price}) поднимет шанс до ${chance}%`;
  if (recommended < current - 2 && forecast.probability >= 0.8) return `Можно скидку поменьше: при ${recommended}% (${price}) шанс уже ${chance}%`;
  return "Цена выглядит оптимальной для этого предложения";
}

export function forecastSource(forecast: {source: string; trainingSamples: number}): string {
  return forecast.source === "TRAINED"
    ? `Модель обучена на ${forecast.trainingSamples} завершённых предложениях`
    : "Пока мало истории продаж — работает базовая модель, она дообучится на реальных данных";
}

/** Why a listing is in the personal row. */
export function pickReasonText(pick: PersonalPick, categoryLabel: (category: FoodCategory) => string): string {
  const detail = pick.reasonDetail;
  switch (pick.reason) {
    case "CATEGORY": return detail ? `Ты часто берёшь: ${categoryLabel(detail as FoodCategory).toLocaleLowerCase("ru-RU")}` : "Похоже на твои заказы";
    case "SIMILAR": return detail ? `Берут те, кто заказывает в «${detail}»` : "Похоже на твои заказы";
    case "REPEAT": return detail ? `Снова в «${detail}»` : "Ты уже заказывал здесь";
    case "POPULAR": return "Популярно у покупателей";
    default: return "Выгодно прямо сейчас";
  }
}
