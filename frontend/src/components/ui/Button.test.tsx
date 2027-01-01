// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { Button, buttonClass } from "./Button";

afterEach(cleanup);

describe("Button", () => {
  it("doesNotSendAFormUnlessItIsASubmitButton", () => {
    const sent = vi.fn((event: SubmitEvent) => event.preventDefault());
    render(
      <form onSubmit={(e) => sent(e.nativeEvent as SubmitEvent)}>
        <Button variant="secondary">Change</Button>
        <Button variant="primary" type="submit">
          Send
        </Button>
      </form>,
    );

    fireEvent.click(screen.getByRole("button", { name: "Change" }));
    expect(sent).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Send" }));
    expect(sent).toHaveBeenCalledTimes(1);
  });

  it("passesButtonPropsThrough", () => {
    const click = vi.fn();
    render(
      <Button variant="quiet" disabled onClick={click} aria-describedby="x">
        Wait
      </Button>,
    );
    const button = screen.getByRole("button", { name: "Wait" });
    expect(button).toHaveProperty("disabled", true);
    expect(button.getAttribute("aria-describedby")).toBe("x");
    fireEvent.click(button);
    expect(click).not.toHaveBeenCalled();
  });

  // Anti-goal: tap targets never shrink below 48 px (min-h-12 is 3rem).
  it("everyVariantIsAtLeast48pxHighAndLooksDifferent", () => {
    const variants = ["primary", "secondary", "quiet"] as const;
    for (const variant of variants) expect(buttonClass(variant).split(" ")).toContain("min-h-12");
    expect(new Set(variants.map(buttonClass)).size).toBe(3);
  });

  it("keepsExtraClassesAfterItsOwn", () => {
    render(
      <Button variant="primary" className="w-full">
        Go
      </Button>,
    );
    expect(screen.getByRole("button").className.endsWith(" w-full")).toBe(true);
  });
});
