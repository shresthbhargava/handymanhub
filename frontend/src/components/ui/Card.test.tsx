// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Card } from "./Card";

afterEach(cleanup);

describe("Card", () => {
  it("isADivUnlessToldOtherwise", () => {
    render(<Card>plain</Card>);
    expect(screen.getByText("plain").tagName).toBe("DIV");
  });

  it("rendersAsTheElementItIsGiven", () => {
    render(
      <ul>
        <Card as="li">a booking</Card>
      </ul>,
    );
    expect(screen.getByRole("listitem").textContent).toBe("a booking");
  });
});
