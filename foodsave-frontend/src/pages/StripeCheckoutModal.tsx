import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { CreditCard, LoaderCircle, ShieldCheck, X } from "lucide-react";
import type { Order, StripeCheckoutSession } from "../types";
import { errText } from "../utils";
import "./StripeCheckoutModal.css";

type Props = {
  order: Order;
  foodPoints: number;
  onStartCheckout: (orderId: string, bonusesToApply: number | null) => Promise<StripeCheckoutSession>;
  onPaid: () => void;
  onClose: () => void;
};

const money = (value: number, currency = "KZT") =>
    new Intl.NumberFormat("ru-KZ", { style: "currency", currency, maximumFractionDigits: 2 }).format(value);

let checkoutLifecyclePromise: Promise<void> = Promise.resolve();

export function StripeCheckoutModal({ order, foodPoints, onStartCheckout, onPaid, onClose }: Props) {
  const checkoutHost = useRef<HTMLDivElement>(null);
  const [loading, setLoading] = useState(false);
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [bonusInput, setBonusInput] = useState("0");
  const [checkout, setCheckout] = useState<StripeCheckoutSession | null>(null);
  const clientSecret = checkout?.clientSecret ?? null;

  async function beginCheckout(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const bonusPoints = Number(bonusInput);
    if (!Number.isSafeInteger(bonusPoints) || bonusPoints < 0 || bonusPoints > foodPoints) {
      setError(`Укажи целое число от 0 до ${foodPoints} бонусов.`);
      return;
    }
    await startCheckout(bonusPoints);
  }

  async function startCheckout(bonusPoints: number | null) {
    if (starting) return;
    setError(null);
    setStarting(true);
    try {
      const session = await onStartCheckout(order.id, bonusPoints);
      if (session.status === "SUCCESS") {
        onPaid();
        return;
      }
      if (session.status !== "PENDING" || !session.clientSecret) {
        throw new Error("Stripe не вернул активную платёжную сессию");
      }
      setCheckout(session);
    } catch (cause) {
      setError(errText(cause, "Не удалось открыть Stripe Checkout"));
    } finally {
      setStarting(false);
    }
  }

  useEffect(() => {
    if (!clientSecret) return;
    let disposed = false;
    let checkoutInstance: StripeEmbeddedCheckoutInstance | null = null;
    setLoading(true);

    const init = async () => {
      if (disposed) return;

      const key = import.meta.env.VITE_STRIPE_PUBLISHABLE_KEY as string | undefined;
      if (!key?.trim()) {
        setError("Не задан VITE_STRIPE_PUBLISHABLE_KEY в .env.local фронтенда.");
        setLoading(false);
        return;
      }

      const host = checkoutHost.current;
      if (!window.Stripe || !host) {
        setError("Не удалось загрузить Stripe.js. Проверь подключение к интернету и обнови страницу.");
        setLoading(false);
        return;
      }

      try {
        const stripe = window.Stripe(key);
        const embedded = await stripe.initEmbeddedCheckout({
          fetchClientSecret: async () => clientSecret,
        });

        if (disposed) {
          embedded.destroy();
          return;
        }

        checkoutInstance = embedded;
        embedded.mount(host);
        setLoading(false);
      } catch (cause) {
        if (!disposed) {
          setError(cause instanceof Error ? cause.message : "Не удалось открыть форму Stripe.");
          setLoading(false);
        }
      }
    };

    checkoutLifecyclePromise = checkoutLifecyclePromise.then(init);

    return () => {
      disposed = true;
      checkoutLifecyclePromise = checkoutLifecyclePromise.then(() => {
        if (checkoutInstance) {
          checkoutInstance.destroy();
          checkoutInstance = null;
        }
      });
    };
  }, [clientSecret]);

  return (
      <div className="stripe-pay-backdrop" role="presentation">
        <section className="stripe-pay-modal" role="dialog" aria-modal="true" aria-labelledby="stripe-pay-heading">
          <button className="stripe-pay-close" type="button" onClick={onClose} aria-label="Закрыть оплату">
            <X size={18} />
          </button>
          <div className="stripe-pay-symbol">
            <CreditCard size={25} />
          </div>
          <span className="stripe-pay-eyebrow">FoodSave · Stripe Checkout</span>
          <h2 id="stripe-pay-heading">Безопасная оплата</h2>
          <div className="stripe-pay-summary">
            <span>{order.listingTitle}</span>
            <strong>{money(Number(checkout?.amount ?? order.totalPrice))}</strong>
            {checkout && checkout.amount !== Number(order.totalPrice) && (
              <small>Списано бонусами: {money(Number(order.totalPrice) - checkout.amount)}</small>
            )}
            <small>
              Заказ № {order.id.slice(0, 8)} · {order.quantity} шт.
            </small>
          </div>
          {!checkout && (
            <form className="bonus-choice" onSubmit={(event) => void beginCheckout(event)}>
              <label htmlFor="bonus-points-input">Сколько бонусов списать?</label>
              <input
                id="bonus-points-input"
                type="number"
                min="0"
                max={foodPoints}
                step="1"
                inputMode="numeric"
                value={bonusInput}
                onChange={(event) => setBonusInput(event.target.value)}
              />
              <small>Баланс: {foodPoints} бонусов · 1 бонус = 1 ₸. Сервер проверит лимит уровня.</small>
              {error && <div className="stripe-pay-error" role="alert">{error}</div>}
              <button className="primary-btn full" type="submit" disabled={starting}>
                {starting ? "Проверяем бонусы…" : "Продолжить к оплате"}
              </button>
              <button
                className="ghost-btn full"
                type="button"
                disabled={starting}
                onClick={() => void startCheckout(null)}
              >
                {starting ? "Рассчитываем максимум…" : "Списать максимум доступных бонусов"}
              </button>
            </form>
          )}
          {loading && (
              <div className="stripe-pay-loading">
                <LoaderCircle className="spin" size={20} /> Загружаем защищённую форму оплаты…
              </div>
          )}
          {checkout && error && <div className="stripe-pay-error" role="alert">{error}</div>}
          <div ref={checkoutHost} className="stripe-checkout-host" />
          {checkout && <p className="stripe-pay-foot">
            <ShieldCheck size={15} /> Данные карты обрабатываются Stripe и не попадают на сервер FoodSave.
          </p>}
        </section>
      </div>
  );
}
