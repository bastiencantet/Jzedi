//! Semantic type scale based on the IntelliJ Platform typography guide.
//! https://plugins.jetbrains.com/docs/intellij/typography.html
use super::tokens::{BASE_FONT_SIZE, scaled};
use gpui::{App, Pixels, Rems, rems};

#[derive(Debug, Default, Clone)]
pub enum TextSize {
    #[default]
    Default,
    Large,
    Small,
    XSmall,
    Ui,
    Editor,
}

impl TextSize {
    pub fn rems(self, cx: &App) -> Rems {
        match self {
            Self::Default | Self::Ui => rems(1.),
            Self::Large => scaled(BASE_FONT_SIZE + 3.),
            Self::Small => scaled(BASE_FONT_SIZE - 1.),
            Self::XSmall => scaled(BASE_FONT_SIZE - 2.),
            Self::Editor => {
                let settings = theme::theme_settings(cx);
                rems(
                    f32::from(settings.buffer_font_size(cx)) / f32::from(settings.ui_font_size(cx)),
                )
            }
        }
    }

    pub fn pixels(self, cx: &App) -> Pixels {
        self.rems(cx)
            .to_pixels(theme::theme_settings(cx).ui_font_size(cx))
    }
}

#[derive(Debug, PartialEq, Eq, PartialOrd, Ord, Hash, Clone, Copy, Default)]
pub enum HeadlineSize {
    XSmall,
    Small,
    #[default]
    Medium,
    Large,
    XLarge,
}

impl HeadlineSize {
    fn offset(&self) -> f32 {
        match self {
            Self::XSmall => 0.,
            Self::Small => 1.,
            Self::Medium => 3.,
            Self::Large => 5.,
            Self::XLarge => 7.,
        }
    }

    pub fn rems(self) -> Rems {
        scaled(BASE_FONT_SIZE + self.offset())
    }

    pub fn line_height(self) -> Rems {
        scaled(BASE_FONT_SIZE + self.offset() + 4.)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gpui::px;

    #[test]
    fn headings_have_room_for_descenders_at_all_scales() {
        for size in [
            HeadlineSize::XSmall,
            HeadlineSize::Small,
            HeadlineSize::Medium,
            HeadlineSize::Large,
            HeadlineSize::XLarge,
        ] {
            for base in [px(11.), px(13.), px(20.)] {
                assert!(size.line_height().to_pixels(base) > size.rems().to_pixels(base));
            }
        }
    }
}
