package com.thenathe.almanac.client.clouds;

import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.thenathe.almanac.api.CloudCells;
import com.thenathe.almanac.api.Storm;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * Top-down pictures of the grouped clouds, a pixel a cell, drawn only when asked for
 * ({@code -Palmanac.cloudPictures=<folder>}): fair weather, and a thunderstorm and a rain storm with the sky round them.
 * Cloud is white, greyed by its shade; open sky blue.
 */
class CloudCoverPictures {
    private static final String FOLDER = System.getProperty("almanac.cloudPictures", "");

    @Test
    void draw() throws IOException {
        assumeFalse(FOLDER.isBlank());
        Path folder = Path.of(FOLDER);
        Files.createDirectories(folder);
        write(new CloudCover(List.of(), 5_000.0, 0.0, 0.0, 12345L).around(20_000.0, 0.0, 200), folder.resolve("grouped-fair.png"));
        Storm thunder = new Storm(7L, 0.0, 0.0, 0L, 10_000, 0.0, 0.0, 1_500.0, 1.4, 0.5, 0.8F, true, 220, 0.5F, 0.1, 1.0);
        Storm rain = new Storm(8L, 3_600.0, 2_400.0, 0L, 10_000, 0.0, 0.0, 900.0, 1.2, 1.9, 0.4F, false, 220, 0.5F, 0.1, 1.0);
        write(new CloudCover(List.of(thunder, rain), 5_000.0, 0.0, 0.0, 12345L).around(1_500.0, 1_000.0, 400),
                folder.resolve("grouped-storms.png"));
    }

    private static void write(CloudCells cells, Path file) throws IOException {
        BufferedImage image = new BufferedImage(cells.width(), cells.depth(), BufferedImage.TYPE_INT_RGB);
        for (int j = 0; j < cells.depth(); j++) {
            for (int i = 0; i < cells.width(); i++) {
                int at = i + j * cells.width();
                int colour = 0x4678C8;
                if (cells.kinds()[at] != CloudCells.NONE) {
                    int grey = Math.round(255 * (1.0F - 0.55F * cells.shades()[at]));
                    colour = grey << 16 | grey << 8 | grey;
                }
                image.setRGB(i, j, colour);
            }
        }
        ImageIO.write(image, "png", file.toFile());
    }
}
