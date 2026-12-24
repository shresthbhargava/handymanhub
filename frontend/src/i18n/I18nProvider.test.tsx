// @vitest-environment jsdom
import { useTranslations } from "next-intl";
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { I18nProvider, useLocale } from "./I18nProvider";

let container: HTMLDivElement;
let root: Root;

function Probe() {
  const t = useTranslations("login");
  const { locale, setLocale } = useLocale();
  return (
    <button onClick={() => setLocale(locale === "hi" ? "en" : "hi")}>
      {t("title")}
    </button>
  );
}

async function render() {
  await act(async () => {
    root.render(
      <I18nProvider>
        <Probe />
      </I18nProvider>,
    );
  });
}

const button = () => container.querySelector("button")!;

describe("I18nProvider", () => {
  beforeEach(() => {
    Object.assign(globalThis, { IS_REACT_ACT_ENVIRONMENT: true });
    localStorage.clear();
    container = document.createElement("div");
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
  });

  it("defaultsToHindi", async () => {
    await render();
    expect(button().textContent).toBe("लॉग इन करें");
    expect(document.documentElement.lang).toBe("hi");
  });

  it("usesTheStoredLocale", async () => {
    localStorage.setItem("hunarsetu.locale", "en");
    await render();
    expect(button().textContent).toBe("Log in");
    expect(document.documentElement.lang).toBe("en");
  });

  it("ignoresAnUnknownStoredLocale", async () => {
    localStorage.setItem("hunarsetu.locale", "fr");
    await render();
    expect(button().textContent).toBe("लॉग इन करें");
  });

  it("setLocaleSwitchesAndRemembers", async () => {
    await render();
    await act(async () => button().click());
    expect(button().textContent).toBe("Log in");
    expect(document.documentElement.lang).toBe("en");
    expect(localStorage.getItem("hunarsetu.locale")).toBe("en");
  });
});
