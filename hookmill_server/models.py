from typing import Literal

from pydantic import BaseModel, ConfigDict, Field


class Input(BaseModel):
    model_config = ConfigDict(extra="forbid")


class MaterialInput(Input):
    title: str
    text: str
    day: str | None = None
    project: str = ""


class SourceInput(Input):
    kind: Literal["daytrail"] = "daytrail"
    name: str = Field(min_length=1)
    url: str
    key: str
    enabled: bool = True


class SourcePatch(Input):
    name: str = Field(default="", min_length=1)
    url: str = ""
    key: str = ""
    enabled: bool = True


class VoicePatch(Input):
    profile: str = Field(default="", min_length=1)
    language: str = Field(default="English", min_length=1)
    max_emoji: int = Field(default=1, ge=0, le=100)
    hashtags: bool = False


class SettingsPatch(Input):
    ai: bool = True
    model: str = Field(default="", min_length=1)
    clean_days: int = Field(0, ge=0, le=3650, description="Move completed posts to the trash after this many days.")
    trash_days: int = Field(30, ge=0, le=3650, description="Empty the trash after this many days; 0 never does.")


class Generate(Input):
    day: str | None = None
    from_: str | None = Field(None, alias="from")
    to: str | None = None
    angle: str | None = None
    count: int = Field(6, ge=1, le=20)


class DraftInput(Input):
    text: str = ""
    parts: list[str] = Field(default_factory=list)
    material_ids: list[int] = Field(default_factory=list)
    asset_ids: list[int] = Field(default_factory=list)
    status: Literal["draft", "ready", "posted", "skipped"] = "draft"
    notes: str = ""
    planned_for: str | None = None
    posted_url: str = ""
    app_id: int | None = None
    app: str | None = Field(None, description="The app it is about, by name; a new name makes a new app.")


class Ids(Input):
    ids: list[int] = Field(min_length=1, max_length=500)


class AppInput(Input):
    name: str


class Moment(Input):
    at: float = Field(ge=0, description="Seconds into the video.")


class Spec(Input):
    size: str | None = None
    width: int | None = None
    height: int | None = None
    seconds: float | None = None
    style: str | None = None


class OrderInput(Input):
    kind: str
    title: str
    brief: str
    material_ids: list[int] = Field(default_factory=list)
    spec: Spec = Field(default_factory=Spec)
    agent: str = "any"
    draft_id: int | None = None


class Index(Input):
    index: int = Field(ge=0)


class Take(Input):
    agents: list[str]
    name: str = "runner"


class Note(Input):
    text: str = Field(min_length=1)


class Finish(Input):
    ok: bool
    summary: str
    draft_text: str = ""
    error: str = ""
