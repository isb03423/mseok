"""A timm ViT with feature maps at power-of-two detector strides."""

import timm
import torch
from torch import nn
from torch.nn import functional as F


class ViTFeaturePyramid(nn.Module):
    def __init__(self, backbone, channels, levels, pretrained=False):
        super().__init__()
        self.vit = timm.create_model(
            backbone, pretrained=pretrained, num_classes=0, global_pool="", dynamic_img_size=True
        )
        if self.vit.patch_embed.patch_size != (16, 16):
            raise ValueError("검출 피라미드에는 패치 크기가 16인 ViT가 필요합니다.")
        data = timm.data.resolve_model_data_config(self.vit)
        self.register_buffer("image_mean", torch.tensor(data["mean"]).view(1, 3, 1, 1))
        self.register_buffer("image_std", torch.tensor(data["std"]).view(1, 3, 1, 1))
        self.projections = nn.ModuleList(
            nn.Sequential(nn.Conv2d(self.vit.num_features, channels, 1), nn.GroupNorm(32, channels))
            for _ in range(levels)
        )

    def forward(self, images):
        _, _, height, width = images.shape
        tokens = self.vit.forward_features((images - self.image_mean) / self.image_std)
        tokens = tokens[:, self.vit.num_prefix_tokens:]
        base = tokens.transpose(1, 2).reshape(len(images), self.vit.num_features, height // 16, width // 16)
        features = [F.interpolate(base, scale_factor=2, mode="nearest"), base]
        for _ in range(len(self.projections) - 2):
            features.append(F.avg_pool2d(features[-1], 2))
        return tuple(project(feature) for project, feature in zip(self.projections, features, strict=True))
