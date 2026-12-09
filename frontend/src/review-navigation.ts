export type ServerReviewStage = "surplus-proposal" | "replan-compare" | "replan-products" | "replan-adjust" | "replan-complete";
export type ReviewPreviewOrigin = "surplus-proposal" | "replan-compare";

export function reviewPreviewOrigin(current: ServerReviewStage, next: ServerReviewStage, origin: ReviewPreviewOrigin): ReviewPreviewOrigin {
  return next === "replan-products" && (current === "surplus-proposal" || current === "replan-compare") ? current : origin;
}

export function previousReviewStage(current: ServerReviewStage, origin: ReviewPreviewOrigin): ServerReviewStage {
  if (current === "replan-adjust") return "replan-products";
  if (current === "replan-products") return origin;
  return "surplus-proposal";
}
