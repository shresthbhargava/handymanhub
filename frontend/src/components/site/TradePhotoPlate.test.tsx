// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/site/en.json";
import hi from "@/i18n/messages/site/hi.json";
import { TradePhotoPlate } from "./TradePhotoPlate";

afterEach(() => {
  cleanup();
  localStorage.clear();
});

describe("TradePhotoPlate", () => {
  // The photos are generated: every plate says so where it can be seen.
  it("showsTheIllustrativeCaptionWithThePhoto", () => {
    for (const [messages, locale] of [
      [hi, "hi"],
      [en, "en"],
    ] as const) {
      localStorage.setItem("hunarsetu.locale", locale);
      render(<TradePhotoPlate name="trade-plumbing" alt={messages.photos.plumbing} width={960} height={720} />, {
        wrapper: I18nProvider,
      });

      const caption = screen.getByText(messages.photos.caption);
      expect(caption.tagName).toBe("FIGCAPTION");
      const plate = caption.closest("figure")!;
      expect(within(plate).getByRole("img", { name: messages.photos.plumbing })).toBeDefined();
      cleanup();
    }
  });
});
