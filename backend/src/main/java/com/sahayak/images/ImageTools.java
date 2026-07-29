package com.sahayak.images;

import com.sahayak.activity.ActivityService;
import com.sahayak.attachments.AttachmentService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * Image-generation tool handed to the LLM — one instance per request, bound
 * to the current user. The result is stored as a normal attachment, so the
 * returned id plugs straight into postImageToLinkedIn and survives for
 * scheduled posts.
 */
public class ImageTools {

    private final ImageGenerationService imageGeneration;
    private final AttachmentService attachments;
    private final ActivityService activity;
    private final Long userId;

    public ImageTools(ImageGenerationService imageGeneration,
                      AttachmentService attachments,
                      ActivityService activity,
                      Long userId) {
        this.imageGeneration = imageGeneration;
        this.attachments = attachments;
        this.activity = activity;
        this.userId = userId;
    }

    @Tool(description = """
            Generate an image from a text description. If the user wants WORDS written \
            on the image (posters, greetings, quote cards), pass them in textOnImage — \
            they are stamped on pixel-perfectly in any language (AI-drawn lettering \
            misspells, this never does). The image is saved as an attachment; the result \
            gives you its id and a markdown line — include that markdown line VERBATIM \
            in your reply so the user actually sees the picture. The attachment id also \
            works with postImageToLinkedIn, including inside scheduled-task instructions.""")
    public String generateImage(
            @ToolParam(description = "Detailed description of the image to create, including style if the user gave one")
            String prompt,
            @ToolParam(description = "EXACT text to write on the image (max ~140 chars), e.g. 'Happy Diwali!'. Empty string when no text is wanted.")
            String textOnImage) {
        try {
            boolean withText = textOnImage != null && !textOnImage.isBlank();
            String scenePrompt = withText
                    // composition hint: keep the lower part calm so the caption band reads well
                    ? prompt + ", composed with a calm, uncluttered lower quarter"
                    : prompt;
            ImageGenerationService.GeneratedImage image = imageGeneration.generate(userId, scenePrompt);

            byte[] bytes = image.bytes();
            String mime = image.mime();
            if (withText) {
                bytes = TextOverlay.apply(bytes, textOnImage);
                mime = "image/png";
            }
            String ext = mime.contains("jpeg") ? "jpg" : "png";
            var ref = attachments.storeGenerated(userId, "generated-" + System.currentTimeMillis() + "." + ext,
                    mime, bytes);
            activity.record(userId, "image", withText
                    ? "Generated an image with text"
                    : "Generated an image");
            return "Image generated and saved as attachment id #" + ref.id() + ". "
                    + "Show it to the user by including this exact markdown line in your reply:\n"
                    + "![Generated image](/api/attachments/" + ref.id() + ")";
        } catch (Exception e) {
            return "ERROR: could not generate the image: " + e.getMessage();
        }
    }
}
