from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    ai_internal_secret: str = "dev-internal-ai-secret-change-me"
    ai_face_model_name: str = "buffalo_s"
    ai_model_version: str = "1.0.0"
    ai_use_gpu: bool = False
    ai_load_models_on_startup: bool = True
    ai_max_payload_bytes: int = 8 * 1024 * 1024  # 8 MB
    ai_max_image_dim: int = 640
    insightface_home: str = "/models/insightface"


settings = Settings()

