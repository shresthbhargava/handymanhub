// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { useTranslations } from "next-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { applyPreferredLanguage, I18nProvider, useLocale } from "./I18nProvider";

function Probe() {
  const t = useTranslations("login");
  const { locale, setLocale } = useLocale();
  return (
    <button onClick={() => setLocale(locale === "hi" ? "en" : "hi")}>
      {t("title")}
    </button>
  );
}

function renderProbe() {
  render(
    <I18nProvider>
      <Probe />
    </I18nProvider>,
  );
}

const button = () => screen.getByRole("button");

describe("I18nProvider", () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it("defaultsToHindi", () => {
    renderProbe();
    expect(button().textContent).toBe("लॉग इन करें");
    expect(document.documentElement.lang).toBe("hi");
  });

  it("usesTheStoredLocale", () => {
    localStorage.setItem("hunarsetu.locale", "en");
    renderProbe();
    expect(button().textContent).toBe("Log in");
    expect(document.documentElement.lang).toBe("en");
  });

  it("ignoresAnUnknownStoredLocale", () => {
    localStorage.setItem("hunarsetu.locale", "fr");
    renderProbe();
    expect(button().textContent).toBe("लॉग इन करें");
  });

  it("setLocaleSwitchesAndRemembers", () => {
    renderProbe();
    fireEvent.click(button());
    expect(button().textContent).toBe("Log in");
    expect(document.documentElement.lang).toBe("en");
    expect(localStorage.getItem("hunarsetu.locale")).toBe("en");
  });

  it("fallsBackToHindiWhenStorageCannotBeRead", () => {
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new DOMException("blocked", "SecurityError");
    });
    renderProbe();
    expect(button().textContent).toBe("लॉग इन करें");
  });

  it("switchesForThisSessionWhenStorageCannotBeWritten", () => {
    const write = vi
      .spyOn(Storage.prototype, "setItem")
      .mockImplementation(() => {
        throw new DOMException("full", "QuotaExceededError");
      });
    renderProbe();
    fireEvent.click(button());
    expect(button().textContent).toBe("Log in");
    expect(document.documentElement.lang).toBe("en");

    // Once writes work again, the choice is saved and storage is trusted again.
    write.mockRestore();
    fireEvent.click(button());
    expect(button().textContent).toBe("लॉग इन करें");
    expect(localStorage.getItem("hunarsetu.locale")).toBe("hi");
  });

  it("appliesThePreferredLanguageOnlyUntilTheUserToggles", () => {
    renderProbe();
    act(() => applyPreferredLanguage("fr"));
    expect(button().textContent).toBe("लॉग इन करें");

    act(() => applyPreferredLanguage("en"));
    expect(button().textContent).toBe("Log in");
    // Not a choice of the user's: another worker's preference may replace it.
    expect(localStorage.getItem("hunarsetu.locale")).toBeNull();
    act(() => applyPreferredLanguage("hi"));
    expect(button().textContent).toBe("लॉग इन करें");

    fireEvent.click(button());
    act(() => applyPreferredLanguage("hi"));
    expect(button().textContent).toBe("Log in");
  });
});
